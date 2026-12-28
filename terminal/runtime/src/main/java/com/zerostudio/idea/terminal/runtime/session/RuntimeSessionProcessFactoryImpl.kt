package com.zerostudio.idea.terminal.runtime.session

import android.content.Context
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import com.zerostudio.idea.terminal.terminal.PipeProcess
import com.zerostudio.idea.terminal.terminal.PtyProcess
import com.zerostudio.idea.terminal.terminal.PtyProcessListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

fun interface RuntimeBackendAuthorizationVerifier {
    fun isAuthorized(token: String, request: RuntimeSessionRequest, rootfs: InstalledRootfs): Boolean

    fun isCommandAuthorized(
        token: String,
        commandId: RuntimeCommandId,
        request: RuntimeCommandRequest,
        rootfs: InstalledRootfs,
    ): Boolean = false
}

object DenyRuntimeBackendAuthorization : RuntimeBackendAuthorizationVerifier {
    override fun isAuthorized(token: String, request: RuntimeSessionRequest, rootfs: InstalledRootfs): Boolean = false
}

sealed interface RuntimeCommandProcessEvent {
    data class Output(val stream: RuntimeOutputStream, val bytes: ByteArray) : RuntimeCommandProcessEvent
    data class Error(val message: String) : RuntimeCommandProcessEvent
}

interface RuntimeCommandSessionProcess : RuntimeSessionProcess {
    val commandEvents: Flow<RuntimeCommandProcessEvent>
    suspend fun writeStdin(bytes: ByteArray)
    suspend fun closeStdin()
}

sealed interface RuntimeSessionProcessEvent {
    data class Output(val bytes: ByteArray) : RuntimeSessionProcessEvent
    data class Error(val message: String) : RuntimeSessionProcessEvent
    data class Exited(val exitCode: Int) : RuntimeSessionProcessEvent
}

interface RuntimePtySessionProcess : RuntimeSessionProcess {
    val events: Flow<RuntimeSessionProcessEvent>
    suspend fun write(bytes: ByteArray)
    suspend fun resize(rows: Int, columns: Int, pixelWidth: Int = 0, pixelHeight: Int = 0)
    suspend fun signal(signal: RuntimeSignal)
}

/**
 * Bridges the registered execution backend implementations to the native PTY.
 * It owns the backend launch plan until process-group death and backend cleanup
 * have both been confirmed.
 */
class RuntimeSessionProcessFactoryImpl(
    context: Context,
    private val backendRegistry: TerminalBackendRegistry,
    private val authorizationVerifier: RuntimeBackendAuthorizationVerifier = DenyRuntimeBackendAuthorization,
) : RuntimeSessionProcessFactory {
    private val appContext = context.applicationContext

    override suspend fun launch(sessionId: RuntimeSessionId, request: RuntimeSessionRequest, rootfs: InstalledRootfs): RuntimeSessionProcess =
        withContext(Dispatchers.IO) {
            require(rootfs.status == RootfsInstallStatus.INSTALLED && rootfs.verified) {
                "Only an integrity-verified installed Rootfs can be launched"
            }
            val backendValue = request.backendId ?: rootfs.backendId
            val backendId = TerminalBackendId.fromPersistedValue(backendValue)
                ?: throw TerminalBackendException.UnsupportedBackend(backendValue)
            val backend = backendRegistry.require(backendId)
            if (!backend.capabilities.supportsInteractiveSessions) {
                throw TerminalBackendException.RuntimeUnavailable(
                    "Backend " + backendId.persistedValue + " does not support PTY sessions",
                )
            }

            val rootConfirmed = if (backendId.requiresRoot) {
                val token = request.backendAuthorizationToken
                    ?: throw TerminalBackendException.PermissionRequired("Chroot requires a verified user-consent token")
                if (!authorizationVerifier.isAuthorized(token, request, rootfs)) {
                    throw TerminalBackendException.PermissionRequired("Chroot authorization token is invalid or expired")
                }
                true
            } else false

            val backendSessionId = sessionId.value
            val environment = LinkedHashMap<String, String>()
            request.environment.forEach { (key, value) -> environment[key] = value }
            environment["TERMIX_ROOTFS_HOME"]?.let { guestHome ->
                ensureGuestHomeDirectory(rootfs, guestHome)
            }
            if (!environment.containsKey("TERM")) environment["TERM"] = "xterm-256color"
            if (!environment.containsKey("LANG")) environment["LANG"] = "C.UTF-8"
            environment["TERMIX_ROOTFS_WORKDIR"] = request.workingDirectory

            val size = request.ptySize
            val launchRequest = RootfsBackendLaunchRequest(
                sessionId = backendSessionId,
                rootfsId = rootfs.rootfsId,
                rootfsDirectory = java.io.File(rootfs.absolutePath),
                appFilesDirectory = appContext.filesDir,
                nativeLibraryDirectory = java.io.File(appContext.applicationInfo.nativeLibraryDir),
                workingDirectory = appContext.filesDir,
                guestWorkingDirectory = request.workingDirectory,
                arguments = emptyList(),
                environment = environment.map { entry -> entry.key + "=" + entry.value },
                rows = size?.rows ?: DEFAULT_ROWS,
                columns = size?.columns ?: DEFAULT_COLUMNS,
                architecture = rootfs.architecture,
                rootAccessConfirmed = rootConfirmed,
                guestCommand = request.command,
                launcherScript = null,
            )
            val plan = backend.createLaunchPlan(launchRequest)
            startPty(plan, backendSessionId, size?.rows ?: DEFAULT_ROWS, size?.columns ?: DEFAULT_COLUMNS)
        }

    /**
     * Create the guest home only after RuntimeSessionSupervisor has acquired
     * the shared Rootfs lease. The application/UI process must never mutate an
     * installed Rootfs before the runtime service owns that lease.
     */
    private fun ensureGuestHomeDirectory(rootfs: InstalledRootfs, guestHome: String) {
        if (!guestHome.startsWith("/") || '\u0000' in guestHome ||
            guestHome.split('/').any { it == ".." }
        ) {
            throw TerminalBackendException.InvalidArguments("Guest HOME must be a safe absolute path")
        }
        val root = java.io.File(rootfs.absolutePath).canonicalFile
        val home = java.io.File(root, guestHome.removePrefix("/")).canonicalFile
        if (home != root && !home.path.startsWith(root.path + java.io.File.separator)) {
            throw TerminalBackendException.InvalidArguments("Guest HOME escapes the selected Rootfs")
        }
        if (!home.isDirectory && !home.mkdirs() && !home.isDirectory) {
            throw TerminalBackendException.InvalidRootfs("Unable to create guest HOME directory: $guestHome")
        }
        home.setReadable(true, false)
        home.setWritable(true, true)
        home.setExecutable(true, false)
    }

    /**
     * A PTY master FD is process-local and is not recoverable from /proc PID
     * metadata. A matching live process is not sufficient to restore its stream.
     */
    override suspend fun launchCommand(
        commandId: RuntimeCommandId,
        request: RuntimeCommandRequest,
        rootfs: InstalledRootfs,
    ): RuntimeSessionProcess = withContext(Dispatchers.IO) {
        require(rootfs.status == RootfsInstallStatus.INSTALLED && rootfs.verified) {
            "Only an integrity-verified installed Rootfs can execute commands"
        }
        val backendValue = request.backendId ?: rootfs.backendId
        val backendId = TerminalBackendId.fromPersistedValue(backendValue)
            ?: throw TerminalBackendException.UnsupportedBackend(backendValue)
        val backend = backendRegistry.require(backendId)
        val rootConfirmed = if (backendId.requiresRoot) {
            val token = request.backendAuthorizationToken
                ?: throw TerminalBackendException.PermissionRequired("Chroot command requires a verified authorization token")
            if (!authorizationVerifier.isCommandAuthorized(token, commandId, request, rootfs)) {
                throw TerminalBackendException.PermissionRequired("Chroot command authorization token is invalid or expired")
            }
            true
        } else false
        val commandSessionId = "cmd_" + commandId.value.replace('-', '_')
        val environment = LinkedHashMap<String, String>()
        if (request.environmentInherit) System.getenv().forEach { (key, value) -> environment[key] = value }
        request.environment.forEach { (key, value) -> environment[key] = value }
        if (!environment.containsKey("LANG")) environment["LANG"] = "C.UTF-8"
        environment["TERMIX_ROOTFS_WORKDIR"] = request.workingDirectory
        val launchRequest = RootfsBackendLaunchRequest(
            sessionId = commandSessionId,
            rootfsId = rootfs.rootfsId,
            rootfsDirectory = java.io.File(rootfs.absolutePath),
            appFilesDirectory = appContext.filesDir,
            nativeLibraryDirectory = java.io.File(appContext.applicationInfo.nativeLibraryDir),
            workingDirectory = appContext.filesDir,
            guestWorkingDirectory = request.workingDirectory,
            arguments = emptyList(),
            environment = environment.map { (key, value) -> "$key=$value" },
            rows = DEFAULT_ROWS,
            columns = DEFAULT_COLUMNS,
            architecture = rootfs.architecture,
            rootAccessConfirmed = rootConfirmed,
            guestCommand = listOf(request.executable) + request.arguments,
            launcherScript = null,
        )
        val plan = backend.createLaunchPlan(launchRequest)
        try {
            startPipe(plan, commandSessionId)
        } catch (error: Throwable) {
            runCatching { plan.cleanupResources() }.onFailure(error::addSuppressed)
            throw error
        }
    }

    override suspend fun attach(record: RuntimeSessionRecord, rootfs: InstalledRootfs): RuntimeSessionProcess? =
        withContext(Dispatchers.IO) {
            val pid = record.processId ?: return@withContext null
            val expectedStart = record.processStartTimeTicks ?: return@withContext null
            val identity = LinuxProcessIdentityReader.read(pid) ?: return@withContext null
            if (identity.processId != pid ||
                identity.startTimeTicks != expectedStart ||
                identity.processGroupId != record.processGroupId
            ) return@withContext null
            null
        }

    override suspend fun terminateOrphan(record: RuntimeSessionRecord): Boolean = withContext(Dispatchers.IO) {
        val pid = record.processId ?: return@withContext true
        val processGroupId = record.processGroupId ?: return@withContext true
        val expectedStart = record.processStartTimeTicks ?: return@withContext false
        if (processGroupId != pid) return@withContext false

        val isChroot = record.backendId?.let { TerminalBackendId.fromPersistedValue(it) } == TerminalBackendId.CHROOT
        // A missing process group proves that the old process tree is gone,
        // even if the numeric PID has since been reused by an unrelated process.
        if (!isProcessGroupAlive(processGroupId)) {
            return@withContext !isChrootNamespaceMarkerPresent(record.sessionId)
        }

        val leader = LinuxProcessIdentityReader.read(pid)
        if (leader != null &&
            (leader.processId != pid ||
                leader.startTimeTicks != expectedStart ||
                leader.processGroupId != processGroupId)
        ) {
            return@withContext false
        }

        // If the leader has exited but descendants remain, the group ID is still
        // allocated to those descendants and can be terminated as one process tree.

        runCatching { Os.kill(-processGroupId, OsConstants.SIGTERM) }
        val termDeadline = SystemClock.elapsedRealtime() + ORPHAN_TERM_GRACE_MILLIS
        while (SystemClock.elapsedRealtime() < termDeadline) {
            if (!isProcessGroupAlive(processGroupId)) {
                return@withContext !isChrootNamespaceMarkerPresent(record.sessionId)
            }
            Thread.sleep(PROCESS_GROUP_POLL_MILLIS)
        }

        // Chroot's TERM trap owns private mount-namespace teardown. Never SIGKILL
        // that helper and then release its Rootfs lease while a namespace marker
        // remains; a later explicitly authorized Chroot launch can recover it.
        if (isChroot) return@withContext false

        runCatching { Os.kill(-processGroupId, OsConstants.SIGKILL) }
        val killDeadline = SystemClock.elapsedRealtime() + PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < killDeadline) {
            if (!isProcessGroupAlive(processGroupId)) return@withContext true
            Thread.sleep(PROCESS_GROUP_POLL_MILLIS)
        }
        !isProcessGroupAlive(processGroupId)
    }

    private fun isChrootNamespaceMarkerPresent(sessionId: String): Boolean {
        val marker = java.io.File(
            appContext.filesDir,
            TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS + "/" + sessionId + ".mntns",
        )
        if (!marker.isFile) return false
        val namespaceId = runCatching { marker.readText().trim() }.getOrNull()
            ?: return true
        if (namespaceId.isBlank()) return true

        val procEntries = java.io.File("/proc").listFiles() ?: return true
        for (entry in procEntries) {
            if (entry.name.isEmpty() || entry.name.any { !it.isDigit() }) continue
            try {
                if (Os.readlink(java.io.File(entry, "ns/mnt").absolutePath) == namespaceId) {
                    return true
                }
            } catch (error: ErrnoException) {
                if (error.errno != OsConstants.ENOENT && error.errno != OsConstants.ESRCH) {
                    return true
                }
            } catch (_: Throwable) {
                return true
            }
        }

        // No process can still reference this mount namespace. Remove only its
        // stale app-private marker; the kernel has already released its mounts.
        if (marker.exists() && !marker.delete()) return true
        return false
    }

    private fun isProcessGroupAlive(processGroupId: Int): Boolean =
        try {
            Os.kill(-processGroupId, 0)
            true
        } catch (error: ErrnoException) {
            when (error.errno) {
                OsConstants.ESRCH -> false
                else -> throw error
            }
        }

    private fun startPty(
        plan: BackendLaunchPlan,
        backendSessionId: String,
        rows: Int,
        columns: Int,
    ): RuntimeSessionProcess {
        val identityRef = AtomicReference<LinuxProcessIdentity?>()
        val leaderExit = CompletableDeferred<Int>()
        val events = MutableSharedFlow<RuntimeSessionProcessEvent>(replay = OUTPUT_REPLAY_FRAMES, extraBufferCapacity = OUTPUT_BUFFER_FRAMES)
        var startedPty: PtyProcess? = null
        try {
            val pty = PtyProcess.start(
                plan.executable.absolutePath,
                plan.workingDirectory.absolutePath,
                plan.arguments.toTypedArray(),
                plan.environment.toTypedArray(),
                rows,
                columns,
                object : PtyProcessListener {
                    override fun onProcessStarted(processId: Int, processGroupId: Int) {
                        val identity = LinuxProcessIdentityReader.read(processId)
                            ?: throw IllegalStateException("Unable to read Linux process identity after forkpty")
                        require(identity.processGroupId == processGroupId) { "PTY process group does not match /proc identity" }
                        identityRef.set(identity)
                    }

                    override fun onOutput(data: ByteArray, length: Int) {
                        if (length <= 0 || length > data.size) return
                        if (!events.tryEmit(RuntimeSessionProcessEvent.Output(data.copyOf(length)))) {
                            events.tryEmit(RuntimeSessionProcessEvent.Error("PTY output backpressure limit exceeded"))
                            identityRef.get()?.let { runCatching { Os.kill(-it.processGroupId, OsConstants.SIGKILL) } }
                        }
                    }

                    override fun onProcessExited(processId: Int, exitCode: Int) {
                        leaderExit.complete(exitCode)
                    }

                    override fun onProcessError(processId: Int, message: String, cause: Throwable?) {
                        events.tryEmit(RuntimeSessionProcessEvent.Error(message))
                        runCatching { Os.kill(-processId, OsConstants.SIGKILL) }
                    }
                },
            )
            startedPty = pty
            val identity = identityRef.get()
                ?: throw IllegalStateException("PTY started without a verifiable Linux process identity")
            return PtyBackedRuntimeSessionProcess(pty, identity, plan, leaderExit, events, backendSessionId)
        } catch (error: Throwable) {
            runCatching { startedPty?.close() }.onFailure(error::addSuppressed)
            runCatching { plan.cleanupResources() }.onFailure(error::addSuppressed)
            throw error
        }
    }

    private fun startPipe(plan: BackendLaunchPlan, commandSessionId: String): RuntimeCommandSessionProcess {
        val identityRef = AtomicReference<LinuxProcessIdentity?>()
        val exit = CompletableDeferred<Int>()
        val events = Channel<RuntimeCommandProcessEvent>(capacity = COMMAND_OUTPUT_BUFFER)
        var started: PipeProcess? = null
        try {
            val pipe = PipeProcess.start(
                plan.executable.absolutePath,
                plan.workingDirectory.absolutePath,
                plan.arguments.toTypedArray(),
                plan.environment.toTypedArray(),
                object : PipeProcess.Listener {
                    override fun onOutput(stream: PipeProcess.Stream, bytes: ByteArray, length: Int) {
                        if (length <= 0 || length > bytes.size) return
                        val mapped = if (stream == PipeProcess.Stream.STDOUT) RuntimeOutputStream.STDOUT else RuntimeOutputStream.STDERR
                        runBlocking {
                            events.send(RuntimeCommandProcessEvent.Output(mapped, bytes.copyOf(length)))
                        }
                    }

                    override fun onStarted(processId: Int, processGroupId: Int) {
                        val identity = LinuxProcessIdentityReader.read(processId)
                        if (identity == null) {
                            // A very short command may exit before /proc is sampled.
                            // The active native waiter still owns it; zero start time
                            // deliberately prevents unsafe reattachment after restart.
                            identityRef.set(LinuxProcessIdentity(processId, 0, processGroupId, 0L))
                        } else {
                            require(identity.processGroupId == processGroupId) { "Pipe process group does not match /proc identity" }
                            identityRef.set(identity)
                        }
                    }

                    override fun onExited(processId: Int, exitCode: Int) {
                        events.close()
                        exit.complete(exitCode)
                    }

                    override fun onError(processId: Int, message: String, cause: Throwable?) {
                        runBlocking { events.send(RuntimeCommandProcessEvent.Error(message)) }
                    }
                },
            )
            started = pipe
            val identity = identityRef.get()
                ?: throw IllegalStateException("Pipe process started without a verifiable Linux process identity")
            return PipeBackedRuntimeCommandProcess(pipe, identity, plan, exit, events, commandSessionId)
        } catch (error: Throwable) {
            runCatching { started?.terminate(false) }.onFailure(error::addSuppressed)
            runCatching { started?.close() }.onFailure(error::addSuppressed)
            throw error
        }
    }

    private companion object {
        const val COMMAND_OUTPUT_BUFFER = 112
        const val DEFAULT_ROWS = 24
        const val DEFAULT_COLUMNS = 80
        const val OUTPUT_REPLAY_FRAMES = 16
        const val OUTPUT_BUFFER_FRAMES = 112
        const val ORPHAN_TERM_GRACE_MILLIS = 5_000L
        const val PROCESS_GROUP_POLL_MILLIS = 100L
        const val PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS = 5_000L
    }
}

private class PipeBackedRuntimeCommandProcess(
    private val pipe: PipeProcess,
    override val identity: LinuxProcessIdentity,
    private val launchPlan: BackendLaunchPlan,
    private val exit: CompletableDeferred<Int>,
    private val eventBus: Channel<RuntimeCommandProcessEvent>,
    private val commandSessionId: String,
) : RuntimeCommandSessionProcess {
    private val cleanupLock = Any()
    private val backendCleanupConfirmed = AtomicBoolean(false)
    override val commandEvents: Flow<RuntimeCommandProcessEvent> = eventBus.receiveAsFlow()

    override suspend fun writeStdin(bytes: ByteArray) = withContext(Dispatchers.IO) {
        pipe.writeStdin(bytes)
    }

    override suspend fun closeStdin() = withContext(Dispatchers.IO) {
        pipe.closeStdin()
    }

    override suspend fun awaitExit(): Int {
        val status = exit.await()
        synchronized(cleanupLock) {
            if (!backendCleanupConfirmed.get()) {
                launchPlan.cleanupResources()
                backendCleanupConfirmed.set(true)
            }
        }
        return status
    }

    override suspend fun terminate(graceful: Boolean) = withContext(Dispatchers.IO) {
        pipe.terminate(graceful)
    }

    override fun close() {
        pipe.close()
        check(pipe.areResourcesClosed()) {
            "Pipe descriptors or reader/waiter threads remain active; Rootfs lease must be retained"
        }
        check(backendCleanupConfirmed.get()) {
            "Backend cleanup was not confirmed for command session $commandSessionId"
        }
    }
}

private class PtyBackedRuntimeSessionProcess(
    private val pty: PtyProcess,
    override val identity: LinuxProcessIdentity,
    private val launchPlan: BackendLaunchPlan,
    private val leaderExit: CompletableDeferred<Int>,
    private val eventBus: MutableSharedFlow<RuntimeSessionProcessEvent>,
    private val backendSessionId: String,
) : RuntimePtySessionProcess {
    private val cleanupLock = Any()
    private val backendCleanupConfirmed = AtomicBoolean(false)

    override val events: Flow<RuntimeSessionProcessEvent> = eventBus.asSharedFlow()

    override suspend fun awaitExit(): Int {
        val exitCode = leaderExit.await()
        if (exitCode == Int.MIN_VALUE) {
            throw IllegalStateException("PTY native waiter did not provide a trustworthy exit status")
        }
        return withContext(Dispatchers.IO) {
            synchronized(cleanupLock) {
                if (!backendCleanupConfirmed.get()) {
                    terminateAndWaitForProcessGroup()
                    launchPlan.cleanupResources()
                    backendCleanupConfirmed.set(true)
                }
            }
            eventBus.tryEmit(RuntimeSessionProcessEvent.Exited(exitCode))
            exitCode
        }
    }

    override suspend fun terminate(graceful: Boolean) {
        withContext(Dispatchers.IO) {
            if (pty.isAlive) {
                val signal = if (graceful) OsConstants.SIGTERM else OsConstants.SIGKILL
                if (!pty.signal(signal) && pty.isAlive) {
                    throw IOException("Unable to signal PTY process group " + identity.processGroupId)
                }
            }
        }
    }

    override suspend fun write(bytes: ByteArray) {
        require(bytes.size <= MAX_INPUT_BYTES) { "PTY input frame exceeds the configured limit" }
        withContext(Dispatchers.IO) {
            if (!pty.isAlive) throw IOException("PTY process is not running")
            pty.write(bytes, 0, bytes.size)
        }
    }

    override suspend fun resize(rows: Int, columns: Int, pixelWidth: Int, pixelHeight: Int) {
        require(rows in 2..300 && columns in 2..500)
        require(pixelWidth >= 0 && pixelHeight >= 0)
        withContext(Dispatchers.IO) {
            if (!pty.isAlive) throw IOException("PTY process is not running")
            pty.resize(rows, columns, pixelWidth, pixelHeight)
        }
    }

    override suspend fun signal(signal: RuntimeSignal) {
        val nativeSignal = when (signal) {
            RuntimeSignal.HUP -> OsConstants.SIGHUP
            RuntimeSignal.INT -> OsConstants.SIGINT
            RuntimeSignal.QUIT -> OsConstants.SIGQUIT
            RuntimeSignal.KILL -> OsConstants.SIGKILL
            RuntimeSignal.TERM -> OsConstants.SIGTERM
            RuntimeSignal.STOP -> OsConstants.SIGSTOP
            RuntimeSignal.CONT -> OsConstants.SIGCONT
            RuntimeSignal.WINCH -> OsConstants.SIGWINCH
        }
        withContext(Dispatchers.IO) {
            if (pty.isAlive && !pty.signal(nativeSignal)) throw IOException("Unable to signal PTY process group")
        }
    }

    override fun close() {
        pty.close()
        check(pty.areResourcesClosed()) {
            "PTY descriptor or reader/waiter thread remains active; Rootfs lease must be retained"
        }
        check(backendCleanupConfirmed.get()) {
            "Backend cleanup was not confirmed for session " + backendSessionId
        }
    }

    private fun terminateAndWaitForProcessGroup() {
        val deadline = SystemClock.elapsedRealtime() + PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS
        while (true) {
            val alive = try {
                Os.kill(-identity.processGroupId, 0)
                true
            } catch (error: ErrnoException) {
                if (error.errno == OsConstants.ESRCH) false else throw error
            }
            if (!alive) return
            runCatching { Os.kill(-identity.processGroupId, OsConstants.SIGKILL) }
            if (SystemClock.elapsedRealtime() >= deadline) {
                throw IllegalStateException("Unable to confirm process group exit: " + identity.processGroupId)
            }
            try {
                Thread.sleep(PROCESS_GROUP_POLL_MILLIS)
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IllegalStateException("Interrupted while waiting for process group cleanup", interrupted)
            }
        }
    }

    private companion object {
        const val MAX_INPUT_BYTES = 64 * 1024
        const val PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val PROCESS_GROUP_POLL_MILLIS = 50L
    }
}
