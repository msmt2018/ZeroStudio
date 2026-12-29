package com.zerostudio.idea.terminal.runtime.hostshell

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Isolated post-install Android Host Shell mode.
 *
 * Strictly excluded from Rootfs deployment, onboarding and TerminalBackendRegistry.
 * Callers must explicitly enforce the onboarding-complete gate before invoking [open].
 */
class AndroidHostShellAdapter(
    private val onboardingCompletedGate: () -> Boolean,
    private val workingDirectory: File = File("/"),
    private val shellExecutable: File = File("/system/bin/sh"),
) : Closeable {

    @Volatile
    private var activeProcess: Process? = null

    fun open(initialEnvironment: Map<String, String> = emptyMap()): AndroidHostShellSession {
        check(onboardingCompletedGate()) {
            "Android Host Shell is only available after Linux Rootfs onboarding completes"
        }
        check(shellExecutable.isFile && shellExecutable.canExecute()) {
            "Android system shell is unavailable: ${shellExecutable.absolutePath}"
        }
        val process = ProcessBuilder(shellExecutable.absolutePath)
            .directory(workingDirectory.takeIf(File::isDirectory) ?: File("/"))
            .redirectErrorStream(true)
            .apply {
                environment().putAll(initialEnvironment)
                environment().putIfAbsent("TERM", "xterm-256color")
            }
            .start()
        activeProcess = process
        return AndroidHostShellSession(process)
    }

    override fun close() {
        val process = activeProcess ?: return
        activeProcess = null
        process.destroy()
        if (!runCatching { process.waitFor(1_500L, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
            process.destroyForcibly()
        }
    }
}

class AndroidHostShellSession internal constructor(
    private val process: Process,
) : Closeable {
    val output: Flow<ByteArray> = flow {
        val buffer = ByteArray(8 * 1024)
        process.inputStream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                emit(buffer.copyOf(read))
            }
        }
    }.flowOn(Dispatchers.IO)

    suspend fun write(bytes: ByteArray) = withContext(Dispatchers.IO) {
        if (!process.isAlive) throw IOException("Android Host Shell is not running")
        process.outputStream.write(bytes)
        process.outputStream.flush()
    }

    suspend fun awaitExit(): Int = withContext(Dispatchers.IO) { process.waitFor() }

    override fun close() {
        process.destroy()
        if (!runCatching { process.waitFor(1_000L, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
            process.destroyForcibly()
        }
        runCatching { process.inputStream.close() }
        runCatching { process.outputStream.close() }
        runCatching { process.errorStream.close() }
    }
}