package com.zerostudio.idea.utils.executioncommand

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Bounded result of one non-interactive command owned by Terminal Runtime.
 *
 * Output is decoded as UTF-8 only after the Runtime stream has completed. The
 * original structured [result] remains available for exit, quota and timeout
 * decisions made by callers.
 */
data class RuntimeCommandExecution(
    val result: RuntimeCommandResult,
    val stdout: String,
    val stderr: String,
    val outputTruncated: Boolean,
) {
    val isSuccess: Boolean
        get() = result.phase == RuntimeExecutionPhase.SUCCEEDED && result.exitStatus == 0
}

/**
 * Runtime-backed command runner for terminal:shell consumers.
 *
 * This class owns only output collection. The injected executor owns command
 * admission, process creation, backend selection, Rootfs leases, cancellation
 * and process-tree teardown.
 */
class RuntimeCommandRunner(
    private val executor: RuntimeCommandExecutor,
    private val maxCollectedOutputBytes: Long = DEFAULT_MAX_COLLECTED_OUTPUT_BYTES,
) {
    init {
        require(maxCollectedOutputBytes in 1L..MAX_OUTPUT_LIMIT_BYTES)
    }

    suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandExecution = coroutineScope {
        val handle = executor.execute(request)
        val output = OutputAccumulator(
            maxBytes = minOf(
                maxCollectedOutputBytes,
                request.resourcePolicy.maxOutputBytes,
                request.outputQuotaBytes ?: Long.MAX_VALUE,
            ),
        )
        val outputJob = launch(start = CoroutineStart.UNDISPATCHED) {
            handle.output.collect(output::append)
        }

        try {
            val result = handle.result.first()
            outputJob.join()
            RuntimeCommandExecution(
                result = result,
                stdout = output.stdout(),
                stderr = output.stderr(),
                outputTruncated = result.outputTruncated || output.truncated,
            )
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                runCatching { handle.cancel() }
                outputJob.cancelAndJoin()
            }
            throw cancelled
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                runCatching { handle.cancel() }
                outputJob.cancel()
                outputJob.join()
            }
            throw failure
        }
    }

    private class OutputAccumulator(
        private val maxBytes: Long,
    ) {
        private val stdout = ByteArrayOutputStream()
        private val stderr = ByteArrayOutputStream()
        private var retainedBytes = 0L

        @Volatile
        var truncated: Boolean = false
            private set

        @Synchronized
        fun append(event: RuntimeOutputEvent) {
            val destination = when (event.stream) {
                RuntimeOutputStream.STDOUT, RuntimeOutputStream.PTY -> stdout
                RuntimeOutputStream.STDERR -> stderr
            }
            val remaining = (maxBytes - retainedBytes).coerceAtLeast(0L)
            val retained = minOf(event.bytes.size.toLong(), remaining).toInt()
            if (retained > 0) {
                destination.write(event.bytes, 0, retained)
                retainedBytes += retained
            }
            if (retained != event.bytes.size) truncated = true
        }

        @Synchronized
        fun stdout(): String = String(stdout.toByteArray(), StandardCharsets.UTF_8)

        @Synchronized
        fun stderr(): String = String(stderr.toByteArray(), StandardCharsets.UTF_8)
    }

    companion object {
        const val DEFAULT_MAX_COLLECTED_OUTPUT_BYTES = 8L * 1024L * 1024L
        const val MAX_OUTPUT_LIMIT_BYTES = 1024L * 1024L * 1024L
    }
}

/**
 * Adapter from the Android Messenger client to the Runtime command executor
 * contract. It deliberately does not create a second process/session owner.
 */
class TerminalRuntimeCommandExecutor(
    private val client: com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeClient,
) : RuntimeCommandExecutor, Closeable {
    override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
        val runtimeCommandId = com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId(
            client.executeCommand(request),
        )
        return object : RuntimeCommandHandle {
            override val commandId = runtimeCommandId
            override val output: Flow<com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent> =
                client.observeCommandOutput(runtimeCommandId)

            override val result: Flow<RuntimeCommandResult> =
                client.observeCommandResult(runtimeCommandId)

            override suspend fun cancel() {
                client.cancelCommand(runtimeCommandId.value)
            }
        }
    }

    override suspend fun cancel(
        commandId: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId,
    ) {
        client.cancelCommand(commandId.value)
    }

    override fun observeOutput(
        commandId: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId,
    ): Flow<com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent> =
        client.observeCommandOutput(commandId)

    override fun observeResult(
        commandId: com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId,
    ): Flow<RuntimeCommandResult> =
        client.observeCommandResult(commandId)

    override fun close() {
        client.close()
    }
}
