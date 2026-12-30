package com.zerostudio.idea.terminal.runtime.session

import android.content.Context
import android.os.SystemClock
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendException
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.proroot.RuntimeProRootInstaller
import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsEnvironmentSnapshot
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import com.zerostudio.idea.terminal.terminal.PipeProcess
import com.zerostudio.idea.terminal.terminal.PtyProcess
import com.zerostudio.idea.terminal.terminal.PtyProcessListener
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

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
 * Runtime-side bridge over :terminal:emulator's PtyProcess / PipeProcess without
 * modifying :terminal:emulator:
 * - Forks exclusively on one dedicated long-lived thread so Linux PR_SET_PDEATHSIG
 *   tracks service lifetime instead of ephemeral Dispatchers.IO workers.
 * - Retries /proc/<pid>/stat briefly in PTY onProcessStarted to handle the
 *   fork() -> setsid() race.
 * - Uses DROP_OLDEST on a large PTY event buffer instead of SIGKILLing live sessions.
 * - Completes exit deferreds even if emulator reports "reader did not terminate".
 */
class RuntimeSessionProcessFactoryImpl(
    context: Context,
    private val backendRegistry: TerminalBackendRegistry,
    private val authorizationVerifier: RuntimeBackendAuthorizationVerifier = DenyRuntimeBackendAuthorization,
) : RuntimeSessionProcessFactory, Closeable {
    private val appContext = context.applicationContext
    private val launcherExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "terminal-process-launcher").apply { isDaemon = true }
    }
    private val launcherDispatcher = launcherExecutor.asCoroutineDispatcher()

    override suspend fun launch(
        sessionId: RuntimeSessionId,
        request: RuntimeSessionRequest,
        rootfs: InstalledRootfs,
    ): RuntimeSessionProcess = withContext(Dispatchers.IO) {
        require(rootfs.status == RootfsInstallStatus.INSTALLED && rootfs.verified) {
            "Only an integrity-verified installed Rootfs can be launched"
        }
        val backendValue = request.backendId ?: rootfs.backendId
        val backendId = TerminalBackendId.fromPersistedValue(backendValue)
            ?: throw TerminalBackendException.UnsupportedBackend(backendValue)
        val backend = backendRegistry.require(backendId)
        if (!backend.capabilities.supportsInteractiveSessions) {
            throw TerminalBackendException.RuntimeUnavailable(
                "Backend ${backendId.persistedValue} does not support PTY sessions",
            )
        }
        ensureProrootAvailableIfNeeded(backendId)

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
        environment.putAll(RootfsEnvironmentSnapshot.filterGuestEnvironment(request.environment))
        environment["TERMIX_ROOTFS_HOME"]?.let { guestHome ->
            ensureGuestHomeDirectory(rootfs, guestHome)
        }
        if (!environment.containsKey("TERM")) environment["TERM"] = "xterm-256color"
        if (!environment.containsKey("LANG")) environment["LANG"] = "C.UTF-8"
        environment["TERMIX_ROOTFS_WORKDIR"] = request.workingDirectory
        writeSessionEnvironmentSnapshot(backendSessionId, environment)

        val size = request.ptySize
        val launchRequest = RootfsBackendLaunchRequest(
            sessionId = backendSessionId,
            rootfsId = rootfs.rootfsId,
            rootfsDirectory = File(rootfs.absolutePath),
            appFilesDirectory = appContext.filesDir,
            nativeLibraryDirectory = File(appContext.applicationInfo.nativeLibraryDir),
            workingDirectory = appContext.filesDir,
            guestWorkingDirectory = request.workingDirectory,
            arguments = request.backendArguments,
            environment = environment.map { (key, value) -> "$key=$value" },
            rows = size?.rows ?: DEFAULT_ROWS,
            columns = size?.columns ?: DEFAULT_COLUMNS,
            architecture = rootfs.architecture,
            rootAccessConfirmed = rootConfirmed,
            guestCommand = request.command,
            launcherScript = null,
        )
        val plan = backend.createLaunchPlan(launchRequest)
        // Fork on the dedicated long-lived launcher thread to avoid PR_SET_PDEATHSIG killing
        // the child when a Dispatchers.IO worker thread is retired after idle timeout.
        withContext(launcherDispatcher) {
            startPty(plan, backendSessionId, size?.rows ?: DEFAULT_ROWS, size?.columns ?: DEFAULT_COLUMNS)
        }
    }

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
        ensureProrootAvailableIfNeeded(backendId)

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
        if (request.environmentInherit) {
            environment.putAll(RootfsEnvironmentSnapshot.filterGuestEnvironment(System.getenv()))
        }
        environment.putAll(RootfsEnvironmentSnapshot.filterGuestEnvironment(request.environment))
        if (!environment.containsKey("LANG")) environment["LANG"] = "C.UTF-8"
        environment["TERMIX_ROOTFS_WORKDIR"] = request.workingDirectory
        writeSessionEnvironmentSnapshot(commandSessionId, environment)

        val launchRequest = RootfsBackendLaunchRequest(
            sessionId = commandSessionId,
            rootfsId = rootfs.rootfsId,
            rootfsDirectory = File(rootfs.absolutePath),
            appFilesDirectory = appContext.filesDir,
            nativeLibraryDirectory = File(appContext.applicationInfo.nativeLibraryDir),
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
            withContext(launcherDispatcher) {
                startPipe(plan, commandSessionId)
            }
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

        runCatching { Os.kill(-processGroupId, OsConstants.SIGTERM) }
        val termDeadline = SystemClock.elapsedRealtime() + ORPHAN_TERM_GRACE_MILLIS
        while (SystemClock.elapsedRealtime() < termDeadline) {
            if (!isProcessGroupAlive(processGroupId)) {
                return@withContext !isChrootNamespaceMarkerPresent(record.sessionId)
            }
            Thread.sleep(PROCESS_GROUP_POLL_MILLIS)
        }

        if (isChroot) return@withContext false

        runCatching { Os.kill(-processGroupId, OsConstants.SIGKILL) }
        val killDeadline = SystemClock.elapsedRealtime() + PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS
        while (SystemClock.elapsedRealtime() < killDeadline) {
            if (!isProcessGroupAlive(processGroupId)) return@withContext true
            Thread.sleep(PROCESS_GROUP_POLL_MILLIS)
        }
        !isProcessGroupAlive(processGroupId)
    }

    private fun ensureProrootAvailableIfNeeded(backendId: TerminalBackendId) {
        if (backendId != TerminalBackendId.PROROOT) return
        val nativeProroot = File(appContext.applicationInfo.nativeLibraryDir, "libproroot.so")
        if (!(nativeProroot.isFile && nativeProroot.canExecute())) {
            RuntimeProRootInstaller.installFromPackage(appContext)
        }
    }

    private fun writeSessionEnvironmentSnapshot(sessionId: String, environment: MutableMap<String, String>) {
        val prefix = runCatching { appContext.filesDir.parentFile?.canonicalFile }.getOrNull() ?: return
        val devEnv = File(prefix, "dev-environment")
        if (!devEnv.isDirectory && !devEnv.mkdirs()) return
        val safeSessionId = sessionId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val envFile = File(devEnv, "env.d/sessions/$safeSessionId.sh")
        runCatching {
            RootfsEnvironmentSnapshot.writeAtomic(envFile, environment)
            environment["TERMIX_ENV_FILE"] = "/opt/zerostudio/env.d/sessions/$safeSessionId.sh"
        }
    }

    private fun ensureGuestHomeDirectory(rootfs: InstalledRootfs, guestHome: String) {
        if (guestHome !in setOf("/root", "/home/zerostudio")) {
            throw TerminalBackendException.InvalidArguments("Guest HOME must be /root or /home/zerostudio")
        }
        val root = File(rootfs.absolutePath).canonicalFile
        val home = File(root, guestHome.removePrefix("/")).canonicalFile
        if (home != root && !home.path.startsWith(root.path + File.separator)) {
            throw TerminalBackendException.InvalidArguments("Guest HOME escapes the selected Rootfs")
        }
        if (!home.isDirectory && !home.mkdirs() && !home.isDirectory) {
            throw TerminalBackendException.InvalidRootfs("Unable to create guest HOME directory: $guestHome")
        }
        home.setReadable(true, false)
        home.setWritable(true, true)
        home.setExecutable(true, false)
    }

    private fun isChrootNamespaceMarkerPresent(sessionId: String): Boolean {
        val marker = File(
            appContext.filesDir,
            TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS + "/" + sessionId + ".mntns",
        )
        if (!marker.isFile) return false
        val namespaceId = runCatching { marker.readText().trim() }.getOrNull() ?: return true
        if (namespaceId.isBlank()) return true
        val procEntries = File("/proc").listFiles() ?: return true
        for (entry in procEntries) {
            if (entry.name.isEmpty() || entry.name.any { !it.isDigit() }) continue
            try {
                if (Os.readlink(File(entry, "ns/mnt").absolutePath) == namespaceId) return true
            } catch (error: ErrnoException) {
                if (error.errno != OsConstants.ENOENT && error.errno != OsConstants.ESRCH) return true
            } catch (_: Throwable) {
                return true
            }
        }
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

    /**
     * termux.c create_subprocess() relies on the child calling setsid(), so right after
     * fork() returns /proc/<pid>/stat may still show the parent's process group briefly.
     */
    private fun awaitProcessGroupIdentity(processId: Int, expectedProcessGroupId: Int): LinuxProcessIdentity {
        val deadline = SystemClock.elapsedRealtime() + IDENTITY_WAIT_TIMEOUT_MILLIS
        var lastIdentity: LinuxProcessIdentity? = null
        while (true) {
            val identity = LinuxProcessIdentityReader.read(processId)
            if (identity != null) {
                lastIdentity = identity
                if (identity.processGroupId == expectedProcessGroupId) return identity
            }
            if (SystemClock.elapsedRealtime() >= deadline) {
                throw IllegalStateException(
                    "PTY process group did not match /proc identity in time: " +
                        "pid=$processId expected=$expectedProcessGroupId actual=${lastIdentity?.processGroupId}",
                )
            }
            Thread.sleep(IDENTITY_POLL_INTERVAL_MILLIS)
        }
    }

    private fun startPty(
        plan: BackendLaunchPlan,
        backendSessionId: String,
        rows: Int,
        columns: Int,
    ): RuntimeSessionProcess {
        val identityRef = AtomicReference<LinuxProcessIdentity?>()
        val ptyRef = AtomicReference<PtyProcess?>()
        val leaderExit = CompletableDeferred<Int>()
        val events = MutableSharedFlow<RuntimeSessionProcessEvent>(
            replay = OUTPUT_REPLAY_FRAMES,
            extraBufferCapacity = OUTPUT_BUFFER_FRAMES,
            onBufferOverflow = BufferOverflow.DROP_OLDEST,
        )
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
                        identityRef.set(awaitProcessGroupIdentity(processId, processGroupId))
                    }

                    override fun onOutput(data: ByteArray, length: Int) {
                        if (length <= 0 || length > data.size) return
                        // PtyProcess.readLoop already copies into a fresh array when length == data.size.
                        val payload = if (length == data.size) data else data.copyOf(length)
                        events.tryEmit(RuntimeSessionProcessEvent.Output(payload))
                    }

                    override fun onProcessExited(processId: Int, exitCode: Int) {
                        leaderExit.complete(exitCode)
                    }

                    override fun onProcessError(processId: Int, message: String, cause: Throwable?) {
                        events.tryEmit(RuntimeSessionProcessEvent.Error(message))
                        // PtyProcess suppresses onProcessExited when the reader thread stays alive after EOF.
                        if (message.contains("reader did not terminate", ignoreCase = true) ||
                            ptyRef.get()?.isAlive == false
                        ) {
                            val code = ptyRef.get()?.exitCode?.takeIf { it != Int.MIN_VALUE } ?: -1
                            leaderExit.complete(code)
                        }
                    }
                },
            )
            startedPty = pty
            ptyRef.set(pty)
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
        val pipeRef = AtomicReference<PipeProcess?>()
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
                        val mapped = if (stream == PipeProcess.Stream.STDOUT) {
                            RuntimeOutputStream.STDOUT
                        } else {
                            RuntimeOutputStream.STDERR
                        }
                        val payload = if (length == bytes.size) bytes else bytes.copyOf(length)
                        sendPipeEventSafely(events, RuntimeCommandProcessEvent.Output(mapped, payload))
                    }

                    override fun onStarted(processId: Int, processGroupId: Int) {
                        val identity = LinuxProcessIdentityReader.read(processId)
                        if (identity == null) {
                            identityRef.set(LinuxProcessIdentity(processId, 0, processGroupId, 0L))
                        } else {
                            require(identity.processGroupId == processGroupId) {
                                "Pipe process group does not match /proc identity"
                            }
                            identityRef.set(identity)
                        }
                    }

                    override fun onExited(processId: Int, exitCode: Int) {
                        events.close()
                        exit.complete(exitCode)
                    }

                    override fun onError(processId: Int, message: String, cause: Throwable?) {
                        sendPipeEventSafely(events, RuntimeCommandProcessEvent.Error(message))
                        // PipeProcess suppresses onExited if readers did not terminate after process death.
                        if (message.contains("readers did not terminate", ignoreCase = true) ||
                            message.contains("exit remains unconfirmed", ignoreCase = true)
                        ) {
                            events.close()
                            val code = pipeRef.get()?.exitCode?.takeIf { it != Int.MIN_VALUE } ?: -1
                            exit.complete(code)
                        }
                    }
                },
            )
            started = pipe
            pipeRef.set(pipe)
            val identity = identityRef.get()
                ?: throw IllegalStateException("Pipe process started without a verifiable Linux process identity")
            return PipeBackedRuntimeCommandProcess(pipe, identity, plan, exit, events, commandSessionId)
        } catch (error: Throwable) {
            events.close()
            runCatching { started?.terminate(false) }.onFailure(error::addSuppressed)
            runCatching { started?.close() }.onFailure(error::addSuppressed)
            throw error
        }
    }

    private fun sendPipeEventSafely(
        channel: Channel<RuntimeCommandProcessEvent>,
        event: RuntimeCommandProcessEvent,
    ) {
        if (channel.isClosedForSend) return
        if (channel.trySend(event).isSuccess) return
        var waitedMillis = 0L
        while (!channel.isClosedForSend &&
            !Thread.currentThread().isInterrupted &&
            waitedMillis < PIPE_BACKPRESSURE_TIMEOUT_MILLIS
        ) {
            if (channel.trySend(event).isSuccess) return
            try {
                Thread.sleep(5L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
            waitedMillis += 5L
        }
        channel.trySend(
            RuntimeCommandProcessEvent.Error("Command output pipe consumer timed out under backpressure"),
        )
    }

    override fun close() {
        launcherDispatcher.close()
        launcherExecutor.shutdown()
    }

    private companion object {
        const val COMMAND_OUTPUT_BUFFER = 512
        const val PIPE_BACKPRESSURE_TIMEOUT_MILLIS = 3_000L
        const val DEFAULT_ROWS = 24
        const val DEFAULT_COLUMNS = 80
        const val OUTPUT_REPLAY_FRAMES = 16
        const val OUTPUT_BUFFER_FRAMES = 2_048
        const val IDENTITY_WAIT_TIMEOUT_MILLIS = 250L
        const val IDENTITY_POLL_INTERVAL_MILLIS = 2L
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
        // PipeProcess.terminate() does not acquire stdinLock, so it safely unblocks a stuck writeStdin().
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
    private val writeMutex = Mutex()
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

    override suspend fun terminate(graceful: Boolean) = withContext(Dispatchers.IO) {
        if (pty.isAlive) {
            val signal = if (graceful) OsConstants.SIGTERM else OsConstants.SIGKILL
            // PtyProcess.signal() does not acquire writeLock, so it can safely kill a blocked writer.
            if (!pty.signal(signal) && pty.isAlive) {
                throw IOException("Unable to signal PTY process group ${identity.processGroupId}")
            }
        }
    }

    override suspend fun write(bytes: ByteArray) {
        require(bytes.size <= MAX_INPUT_BYTES) { "PTY input frame exceeds the configured limit" }
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                if (!pty.isAlive) throw IOException("PTY process is not running")
                var offset = 0
                while (offset < bytes.size) {
                    val chunk = minOf(WRITE_CHUNK_BYTES, bytes.size - offset)
                    pty.write(bytes, offset, chunk)
                    offset += chunk
                }
            }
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
            "Backend cleanup was not confirmed for session $backendSessionId"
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
                throw IllegalStateException("Unable to confirm process group exit: ${identity.processGroupId}")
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
        const val WRITE_CHUNK_BYTES = 4 * 1024
        const val PROCESS_GROUP_CLEANUP_TIMEOUT_MILLIS = 15_000L
        const val PROCESS_GROUP_POLL_MILLIS = 50L
    }
}