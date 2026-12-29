package com.zerostudio.idea.terminal.runtime.rootfs

import android.content.Context
import com.zerostudio.idea.terminal.runtime.backend.api.RootfsBackendLaunchRequest
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendRegistry
import com.zerostudio.idea.terminal.runtime.backend.chroot.ChrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.ProrootBackend
import com.zerostudio.idea.terminal.runtime.backend.proot.ProotBackend
import com.zerostudio.idea.terminal.runtime.backend.proroot.RuntimeProRootInstaller
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.RuntimeRootfsBootstrapperRegistry
import java.io.File
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Runs distro bootstrap commands through the exact backend selected for the
 * Rootfs. It never falls back to Android Shell or an unrelated PRoot launcher.
 */
class RuntimeRootfsBootstrapCoordinator(
    context: Context,
    private val backendRegistry: TerminalBackendRegistry = TerminalBackendRegistry(
        listOf(ProotBackend(), ProrootBackend(), ChrootBackend()),
    ),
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
            TerminalBackendId.PROOT -> {
                val proot = File(nativeLibraryDirectory, "libproot.so")
                val loader = File(nativeLibraryDirectory, "libloader.so")
                check(proot.isFile && proot.canRead()) { "Bundled PRoot executable is missing: $proot" }
                check(loader.isFile && loader.canExecute()) { "Bundled PRoot loader is missing: $loader" }
            }
            TerminalBackendId.PROROOT -> RuntimeProRootInstaller.verifyPackage(appContext)
            TerminalBackendId.CHROOT -> Unit
        }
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
            else line.substring(0, separator).trim() to
                line.substring(separator + 1).trim().trim('"', '\'')
        }.toMap()
        val bootstrapper = RuntimeRootfsBootstrapperRegistry().resolve(metadata)
            ?: throw IllegalArgumentException(
                "Unsupported Rootfs distribution for initialization: ${metadata["ID"].orEmpty()}",
            )
        val backend = backendRegistry.require(backendId)
        if (backend.id == TerminalBackendId.PROROOT) {
            RuntimeProRootInstaller.installFromPackage(appContext)
        }
        val script = bootstrapper.bootstrapScript()
        onProgress(
            RuntimeRootfsInstallProgress(
                stage = RuntimeRootfsInstallStage.INITIALIZING,
                currentEntry = "Preparing ${metadata["ID"]} guest package environment with ${backend.id.persistedValue}",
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
            onProgress(
                RuntimeRootfsInstallProgress(
                    stage = RuntimeRootfsInstallStage.INITIALIZING,
                    currentEntry = line,
                ),
            )
        }
        check(File(rootfsDirectory, READY_MARKER).isFile) {
            "Rootfs bootstrap exited successfully without writing its readiness marker"
        }
    }

    private fun execute(
        plan: com.zerostudio.idea.terminal.runtime.backend.api.BackendLaunchPlan,
        onOutput: (String) -> Unit,
    ) {
        val process = try {
            ProcessBuilder(
                buildList {
                    add(plan.executable.absolutePath)
                    addAll(plan.arguments)
                },
            ).directory(plan.workingDirectory).apply {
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
                                val remaining = MAX_OUTPUT_CHARS - output.length
                                output.append(line.take(remaining)).append('\n')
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

        try {
            // Bootstrap scripts are non-interactive. Closing stdin prevents a
            // guest command from waiting forever for input that is never sent.
            process.outputStream.close()
            reader.start()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(BOOTSTRAP_TIMEOUT_MILLIS)
            while (true) {
                if (Thread.currentThread().isInterrupted) {
                    throw InterruptedException("Rootfs bootstrap was cancelled")
                }
                if (process.waitFor(WAIT_POLL_MILLIS, TimeUnit.MILLISECONDS)) break
                if (System.nanoTime() >= deadline) {
                    process.destroy()
                    if (!process.waitFor(TERMINATE_GRACE_MILLIS, TimeUnit.MILLISECONDS)) {
                        process.destroyForcibly()
                        process.waitFor(TERMINATE_GRACE_MILLIS, TimeUnit.MILLISECONDS)
                    }
                    throw IllegalStateException("Rootfs bootstrap timed out after 45 minutes")
                }
            }
            reader.join(READER_JOIN_MILLIS)
            readerFailure.get()?.let { throw IllegalStateException("Unable to read Rootfs bootstrap output", it) }
            val exitCode = process.exitValue()
            if (exitCode != 0) {
                val detail = synchronized(output) { output.toString().takeLast(MAX_ERROR_CHARS).trim() }
                throw IllegalStateException(
                    "Rootfs bootstrap via ${plan.backendId.persistedValue} failed (exit $exitCode)" +
                        if (detail.isBlank()) "" else ":\n$detail",
                )
            }
        } catch (interrupted: InterruptedException) {
            process.destroy()
            if (!process.waitFor(TERMINATE_GRACE_MILLIS, TimeUnit.MILLISECONDS)) process.destroyForcibly()
            Thread.currentThread().interrupt()
            throw interrupted
        } finally {
            if (process.isAlive) process.destroyForcibly()
            runCatching { reader.join(READER_JOIN_MILLIS) }
            runCatching { process.inputStream.close() }
            runCatching { process.outputStream.close() }
            runCatching { process.errorStream.close() }
            plan.cleanupResources()
        }
    }

    private fun readBoundedOutputLines(
        reader: java.io.Reader,
        onLine: (String) -> Unit,
    ) {
        val readBuffer = CharArray(OUTPUT_READ_BUFFER_CHARS)
        val lineBuffer = StringBuilder(MAX_PROGRESS_LINE_CHARS)
        var lineHasContent = false
        while (true) {
            val count = reader.read(readBuffer)
            if (count < 0) break
            for (index in 0 until count) {
                val character = readBuffer[index]
                if (character == '\n' || character == '\r') {
                    if (lineHasContent || lineBuffer.isNotEmpty()) {
                        onLine(lineBuffer.toString())
                    }
                    lineBuffer.setLength(0)
                    lineHasContent = false
                } else {
                    lineHasContent = true
                    if (lineBuffer.length < MAX_PROGRESS_LINE_CHARS) {
                        lineBuffer.append(character)
                    }
                }
            }
        }
        if (lineHasContent || lineBuffer.isNotEmpty()) {
            onLine(lineBuffer.toString())
        }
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
