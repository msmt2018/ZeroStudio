package com.zerostudio.idea.utils.executioncommand

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeCommandRunnerTest {
    @Test
    fun collectsStdoutAndStderrSeparately() = runBlocking {
        val executor = FakeExecutor(
            output = listOf(
                output(RuntimeOutputStream.STDOUT, "hello "),
                output(RuntimeOutputStream.STDERR, "warning"),
                output(RuntimeOutputStream.STDOUT, "world"),
            ),
            result = result(RuntimeExecutionPhase.SUCCEEDED, 0),
        )

        val execution = RuntimeCommandRunner(executor).execute(request())

        assertTrue(execution.isSuccess)
        assertEquals("hello world", execution.stdout)
        assertEquals("warning", execution.stderr)
        assertFalse(execution.outputTruncated)
    }

    @Test
    fun capsCollectedOutputWithoutStoppingStreamDrain() = runBlocking {
        val executor = FakeExecutor(
            output = listOf(
                output(RuntimeOutputStream.STDOUT, "123456"),
                output(RuntimeOutputStream.STDERR, "abcdef"),
            ),
            result = result(RuntimeExecutionPhase.SUCCEEDED, 0),
        )

        val execution = RuntimeCommandRunner(
            executor = executor,
            maxCollectedOutputBytes = 8L,
        ).execute(request())

        assertEquals("123456", execution.stdout)
        assertEquals("ab", execution.stderr)
        assertTrue(execution.outputTruncated)
        assertEquals(2, executor.drainedEvents)
    }

    @Test
    fun nonZeroExitIsNotReportedAsSuccess() = runBlocking {
        val execution = RuntimeCommandRunner(
            FakeExecutor(emptyList(), result(RuntimeExecutionPhase.FAILED, 127)),
        ).execute(request())

        assertFalse(execution.isSuccess)
        assertEquals(127, execution.result.exitStatus)
    }

    private fun request() = RuntimeCommandRequest(
        rootfsId = RootfsId("ubuntu-test"),
        executable = "/bin/echo",
    )

    private fun output(stream: RuntimeOutputStream, text: String) = RuntimeOutputEvent(
        commandId = RuntimeCommandId("command-1"),
        sequence = 0L,
        stream = stream,
        bytes = text.toByteArray(Charsets.UTF_8),
        timestampEpochMillis = 1L,
    )

    private fun result(phase: RuntimeExecutionPhase, exitCode: Int) = RuntimeCommandResult(
        commandId = RuntimeCommandId("command-1"),
        phase = phase,
        exitStatus = exitCode,
        startedAtEpochMillis = 1L,
        completedAtEpochMillis = 2L,
        stdoutBytes = 0L,
        stderrBytes = 0L,
        outputTruncated = false,
    )

    private class FakeExecutor(
        private val output: List<RuntimeOutputEvent>,
        private val result: RuntimeCommandResult,
    ) : RuntimeCommandExecutor {
        var drainedEvents = 0
            private set

        override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle =
            object : RuntimeCommandHandle {
                override val commandId = this@FakeExecutor.result.commandId
                override val output: Flow<RuntimeOutputEvent> = flow {
                    this@FakeExecutor.output.forEach { event ->
                        drainedEvents += 1
                        emit(event)
                    }
                }
                override val result: Flow<RuntimeCommandResult> = flowOf(this@FakeExecutor.result)
                override suspend fun cancel() = Unit
            }

        override suspend fun cancel(commandId: RuntimeCommandId) = Unit
        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> = flowOf()
        override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> = flowOf(result)
    }
}
