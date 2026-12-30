package com.zerostudio.idea.terminal.runtime.rootfs

import android.content.Context
import android.os.Build
import android.os.Process
import java.util.zip.ZipFile
import com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.RuntimeProRootInstaller
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.GenericPosixBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.RuntimeRootfsBootstrapperRegistry
import java.io.File
import java.io.InputStreamReader
import java.io.Reader
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Coordinates distro initialization after safe extraction.
 * - Generic POSIX Rootfs images use backend-free filesystem initialization (no guest backend launched).
 * - Distro-specific bootstrappers (Ubuntu/Debian/Alpine/Arch) execute inside the selected backend.
 */
class RuntimeRootfsBootstrapCoordinator(
    context: Context,
    private val backendRegistry: TerminalBackendRegistry = TerminalBackendRegistry(
        listOf(ProotBackend(), ProrootBackend(), ChrootBackend()),
    ),
    private val bootstrapperRegistry: RuntimeRootfsBootstrapperRegistry =
        RuntimeRootfsBootstrapperRegistry(allowGenericFallback = true),
) {
    private val appContext = context.applicationContext
    private val appFilesDirectory = appContext.filesDir
    private val nativeLibraryDirectory = File(appContext.applicationInfo.nativeLibraryDir)

    fun preflight(backendId: String, rootAccessConfirmed: Boolean) {
        val backend = backendRegistry.require(backendId)
        if (backend.id == TerminalBackendId.CHROOT && !rootAccessConfirmed) {
            throw SecurityException("Chroot requires explicit user confirmation before Rootfs deployment")
        }
        when (backend.id) {
            TerminalBackendId.PROOT -> verifyBundledProotPayload()
            TerminalBackendId.PROROOT -> {
                val nativeProroot = File(nativeLibraryDirectory, "libproroot.so")
                if (!(nativeProroot.isFile && nativeProroot.canExecute())) {
                    RuntimeProRootInstaller.verifyPackage(appContext)
                }
            }
            TerminalBackendId.CHROOT -> Unit
        }
    }

    
    /**
     * PRoot is an executable ELF payload, not a JNI library loaded by System.loadLibrary().
     * Android must extract it from the APK into nativeLibraryDir before the system linker
     * can execute it. Report both installed and APK state to distinguish packaging from
     * application-context/path mismatches.
     */
    private fun verifyBundledProotPayload() {
        val applicationInfo = appContext.applicationInfo
        val nativeDirectory = File(applicationInfo.nativeLibraryDir).canonicalFile
        val proot = File(nativeDirectory, "libproot.so")
        val loader = File(nativeDirectory, "libloader.so")
        val missingOrInvalid = !proot.isFile || !proot.canRead() || !proot.canExecute() ||
            !loader.isFile || !loader.canRead() || !loader.canExecute()
        if (!missingOrInvalid) return

        val installedEntries = nativeDirectory.list()?.sorted()?.joinToString() ?: "<unreadable-or-missing>"
        val apkNativeEntries = runCatching {
            ZipFile(applicationInfo.sourceDir).use { apk ->
                apk.entries().asSequence()
                    .map { it.name }
                    .filter { it.startsWith("lib/") && (it.endsWith("/libproot.so") || it.endsWith("/libloader.so")) }
                    .sorted()
                    .joinToString()
                    .ifBlank { "<no PRoot entries>" }
            }
        }.getOrElse { "<unable to inspect APK: ${it.javaClass.simpleName}: ${it.message}>" }

        throw IllegalStateException(
            "Bundled :terminal:proot payload is not executable from nativeLibraryDir. " +
                "package=${appContext.packageName}, " +
                "processIs64Bit=${Process.is64Bit()}, " +
                "supportedAbis=${Build.SUPPORTED_ABIS.joinToString()}, " +
                "sourceDir=${applicationInfo.sourceDir}, " +
                "nativeLibraryDir=${nativeDirectory}, " +
                "proot(isFile=${proot.isFile},canRead=${proot.canRead()},canExecute=${proot.canExecute()}), " +
                "loader(isFile=${loader.isFile},canRead=${loader.canRead()},canExecute=${loader.canExecute()}), " +
                "installedNativeEntries=[${installedEntries}], " +
                "apkNativeEntries=[${apkNativeEntries}]. " +
                "Check extractNativeLibs and the final APK ABI entries.",
        )
    }

    fun initialize(
        rootfsId: String,
        rootfsDirectory: File,
        backendId: String,
        architecture: String,
        rootAccessConfirmed: Boolean,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        require(rootfsDirectory.isDirectory) { "Rootfs directory does not exist: $rootfsDirectory" }
        val osRelease = File(rootfsDirectory, "etc/os-release")
        require(osRelease.isFile) { "Rootfs is missing /etc/os-release" }
        val metadata = osRelease.readLines().mapNotNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) null
            else line.substring(0, separator).trim() to line.substring(separator + 1).trim().trim('"', '\'')
        }.toMap()
        val bootstrapper = bootstrapperRegistry.resolve(metadata)
            ?: throw IllegalArgumentException(
                "Unsupported Rootfs distribution for initialization: ${metadata["ID"].orEmpty()}",
            )

        // Backend-neutral fast path for generic custom/local Rootfs images.
        if (bootstrapper is GenericPosixBootstrapper) {
            initializeFilesystemOnly(rootfsDirectory, metadata["ID"].orEmpty(), onProgress)
            return
        }

        // Validate the selected backend before preparing any guest process.
        // Generic filesystem-only Rootfs images have already returned above.
        preflight(backendId, rootAccessConfirmed)
        val backend = backendRegistry.require(backendId)
        if (backend.id == TerminalBackendId.PROROOT) {
            val nativeProroot = File(nativeLibraryDirectory, "libproroot.so")
            if (!(nativeProroot.isFile && nativeProroot.canExecute())) {
                RuntimeProRootInstaller.installFromPackage(appContext)
            }
        }
        val script = bootstrapper.bootstrapScript()
        onProgress(
            RuntimeRootfsInstallProgress(
                stage = RuntimeRootfsInstallStage.INITIALIZING,
                currentEntry = "Preparing ${metadata["ID"]} guest environment with ${backend.id.persistedValue}",
            ),
        )
        check(appFilesDirectory.isDirectory || appFilesDirectory.mkdirs()) {
            "Unable to create Terminal Runtime application files directory"
        }
        val plan = backend.createLaunchPlan(
            RootfsBackendLaunchRequest(
                sessionId = "bootstrap-" + UUID.randomUUID().toString().replace("-", ""),
                rootfsId = rootfsId,
                rootfsDirectory = rootfsDirectory,
                appFilesDirectory = appFilesDirectory,
                nativeLibraryDirectory = nativeLibraryDirectory,
                workingDirectory = appContext.filesDir,
                guestWorkingDirectory = "/",
                arguments = emptyList(),
                environment = listOf(
                    "TERM=xterm-256color",
                    "LANG=C.UTF-8",
                    "TERMIX_ROOTFS_ROOT=1",
                    "DEBIAN_FRONTEND=noninteractive",
                    "NEEDRESTART_MODE=a",
                ),
                rows = 24,
                columns = 80,
                architecture = architecture,
                rootAccessConfirmed = rootAccessConfirmed,
                guestCommand = listOf("/bin/sh", "-c", script),
            ),
        )
        File(rootfsDirectory, READY_MARKER).delete()
        execute(plan) { line ->
            onProgress(RuntimeRootfsInstallProgress(RuntimeRootfsInstallStage.INITIALIZING, currentEntry = line))
        }
        check(File(rootfsDirectory, READY_MARKER).isFile) {
            "Rootfs bootstrap exited successfully without writing its readiness marker"
        }
    }

    private fun initializeFilesystemOnly(
        rootfsDirectory: File,
        distroId: String,
        onProgress: (RuntimeRootfsInstallProgress) -> Unit,
    ) {
        onProgress(
            RuntimeRootfsInstallProgress(
                stage = RuntimeRootfsInstallStage.INITIALIZING,
                currentEntry = "Initializing generic POSIX Rootfs (${distroId.ifBlank { "unknown" }}) without invoking a guest backend",
            ),
        )
        listOf("root", "run", "var/run", "var/lock", "tmp", "var/tmp", "etc/profile.d").forEach { relative ->
            File(rootfsDirectory, relative).apply {
                if (!exists() && !mkdirs()) {
                    throw IllegalStateException("Unable to create /$relative in Rootfs")
                }
            }
        }
        val shellReady = File(rootfsDirectory, "bin/sh").canExecute() ||
            File(rootfsDirectory, "usr/bin/sh").canExecute()
        check(shellReady) { "Generic Rootfs has no executable /bin/sh or /usr/bin/sh" }
        File(rootfsDirectory, READY_MARKER).writeText("generic-filesystem-init\n", Charsets.UTF_8)
    }

    private fun execute(plan: BackendLaunchPlan, onOutput: (String) -> Unit) {
        val rootfsArgumentIndex = plan.arguments.indexOf("-r")
        val rootfsArgument = if (rootfsArgumentIndex >= 0) {
            plan.arguments.getOrNull(rootfsArgumentIndex + 1)
        } else null
        val shellFlagIndex = plan.arguments.indexOfFirst { it == "-c" || it == "-lc" }
        val guestShell = plan.arguments.getOrNull(shellFlagIndex - 1) ?: "<backend-defined>"
        onOutput(
            "[bootstrap] backend=${plan.backendId.persistedValue} " +
                "executable=${plan.executable.absolutePath} " +
                "rootfs=${rootfsArgument ?: "<backend-managed>"} " +
                "guestShell=$guestShell " +
                "workingDirectory=${plan.workingDirectory.absolutePath}",
        )
        val process = try {
            ProcessBuilder(buildList { add(plan.executable.absolutePath); addAll(plan.arguments) })
                .directory(plan.workingDirectory)
                .apply {
                    environment().clear()
                    plan.environment.forEach { entry ->
                        val separator = entry.indexOf('=')
                        require(separator > 0) { "Invalid backend environment entry" }
                        environment()[entry.substring(0, separator)] = entry.substring(separator + 1)
                    }
                    redirectErrorStream(true)
                }.start()
        } catch (error: Throwable) {
            runCatching { plan.cleanupResources() }
            throw IllegalStateException(
                "Unable to launch Rootfs bootstrap through ${plan.backendId.persistedValue}: ${error.message}",
                error,
            )
        }

        val output = StringBuilder()
        val readerFailure = AtomicReference<Throwable?>(null)
        val reader = Thread({
            try {
                InputStreamReader(process.inputStream, Charsets.UTF_8).use { stream ->
                    readBoundedOutputLines(stream) { line ->
                        synchronized(output) {
                            if (output.length < MAX_OUTPUT_CHARS) {
                                output.append(line.take(MAX_OUTPUT_CHARS - output.length)).append('\n')
                            }
                        }
                        try {
                            onOutput(line)
                        } catch (callbackFailure: Throwable) {
                            readerFailure.compareAndSet(null, callbackFailure)
                        }
                    }
                }
            } catch (error: Throwable) {
                readerFailure.set(error)
            }
        }, "rootfs-bootstrap-output").apply { isDaemon = true }

        var primaryFailure: Throwable? = null
        try {
            process.outputStream.close()
            reader.start()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BOOTSTRAP_TIMEOUT_MILLIS)
            while (true) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException("Rootfs bootstrap was cancelled")
                if (process.waitFor(WAIT_POLL_MILLIS, TimeUnit.MILLISECONDS)) break
                if (System.nanoTime() >= deadline) {
                    throw IllegalStateException("Rootfs bootstrap timed out after 45 minutes")
                }
            }
            reader.join(READER_JOIN_MILLIS)
            if (reader.isAlive) {
                runCatching { process.inputStream.close() }
                reader.join(READER_JOIN_MILLIS)
            }
            check(!reader.isAlive) {
                "Rootfs bootstrap output reader did not terminate after the guest process exited"
            }
            readerFailure.get()?.let { throw IllegalStateException("Unable to read Rootfs bootstrap output", it) }
            val exitCode = process.exitValue()
            if (exitCode != 0) {
                val detail = synchronized(output) { output.toString().takeLast(MAX_ERROR_CHARS).trim() }
                val diagnostic = detail.ifBlank {
                    "The guest process emitted no stdout/stderr before exiting. " +
                        "Check the selected backend executable, guest shell, mount targets and PRoot tracee startup."
                }
                throw IllegalStateException(
                    "Rootfs bootstrap via ${plan.backendId.persistedValue} failed (exit $exitCode). " +
                        "executable=${plan.executable.absolutePath}; " +
                        "guestShell=$guestShell; rootfs=${rootfsArgument ?: "<backend-managed>"}; " +
                        "workingDirectory=${plan.workingDirectory.absolutePath}:\n$diagnostic",
                )
            }
            onOutput("[bootstrap] guest process exited successfully (exit 0)")
        } catch (error: Throwable) {
            primaryFailure = error
            throw error
        } finally {
            var cleanupFailure: Throwable? = null
            var interruptedDuringCleanup = Thread.interrupted()
            try {
                if (process.isAlive) {
                    process.destroy()
                    var stopped = try {
                        process.waitFor(TERMINATE_GRACE_MILLIS, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        interruptedDuringCleanup = true
                        false
                    }
                    if (!stopped) {
                        process.destroyForcibly()
                        stopped = try {
                            process.waitFor(TERMINATE_GRACE_MILLIS, TimeUnit.MILLISECONDS)
                        } catch (_: InterruptedException) {
                            interruptedDuringCleanup = true
                            false
                        }
                    }
                    check(stopped) {
                        "Unable to confirm Rootfs bootstrap backend process termination; backend resources were retained"
                    }
                }
            } catch (error: Throwable) {
                cleanupFailure = error
            }
            try {
                runCatching { process.inputStream.close() }
                runCatching { process.outputStream.close() }
                runCatching { process.errorStream.close() }
                if (reader.isAlive) {
                    try {
                        reader.join(READER_JOIN_MILLIS)
                    } catch (_: InterruptedException) {
                        interruptedDuringCleanup = true
                    }
                }
                if (reader.isAlive) {
                    runCatching { process.inputStream.close() }
                    try {
                        reader.join(READER_JOIN_MILLIS)
                    } catch (_: InterruptedException) {
                        interruptedDuringCleanup = true
                    }
                }
            } catch (error: Throwable) {
                if (cleanupFailure == null) cleanupFailure = error else cleanupFailure.addSuppressed(error)
            }
            if (process.isAlive) {
                val error = IllegalStateException(
                    "Rootfs bootstrap backend is still alive; refusing to delete its temporary runtime resources",
                )
                if (cleanupFailure == null) cleanupFailure = error else cleanupFailure.addSuppressed(error)
            } else {
                try {
                    plan.cleanupResources()
                } catch (error: Throwable) {
                    if (cleanupFailure == null) cleanupFailure = error else cleanupFailure.addSuppressed(error)
                }
            }
            if (primaryFailure is InterruptedException) interruptedDuringCleanup = true
            if (interruptedDuringCleanup) Thread.currentThread().interrupt()
            cleanupFailure?.let { cleanupError ->
                val originalFailure = primaryFailure
                if (originalFailure != null) originalFailure.addSuppressed(cleanupError) else throw cleanupError
            }
        }
    }

    private fun readBoundedOutputLines(reader: Reader, onLine: (String) -> Unit) {
        val readBuffer = CharArray(OUTPUT_READ_BUFFER_CHARS)
        val lineBuffer = StringBuilder(MAX_PROGRESS_LINE_CHARS)
        var lineHasContent = false
        while (true) {
            val count = reader.read(readBuffer)
            if (count < 0) break
            for (index in 0 until count) {
                val ch = readBuffer[index]
                if (ch == '\n' || ch == '\r') {
                    if (lineHasContent || lineBuffer.isNotEmpty()) onLine(lineBuffer.toString())
                    lineBuffer.setLength(0)
                    lineHasContent = false
                } else {
                    lineHasContent = true
                    if (lineBuffer.length < MAX_PROGRESS_LINE_CHARS) lineBuffer.append(ch)
                }
            }
        }
        if (lineHasContent || lineBuffer.isNotEmpty()) onLine(lineBuffer.toString())
    }

    companion object {
        const val OUTPUT_READ_BUFFER_CHARS = 4 * 1024
        const val READY_MARKER = ".zerostudio-runtime-bootstrap-ready"
        const val BOOTSTRAP_TIMEOUT_MILLIS = 45 * 60 * 1000L
        const val WAIT_POLL_MILLIS = 250L
        const val TERMINATE_GRACE_MILLIS = 5_000L
        const val READER_JOIN_MILLIS = 5_000L
        const val MAX_OUTPUT_CHARS = 128 * 1024
        const val MAX_ERROR_CHARS = 12 * 1024
        const val MAX_PROGRESS_LINE_CHARS = 512
    }
}