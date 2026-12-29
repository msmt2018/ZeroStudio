package com.zerostudio.idea.utils.executioncommand

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeCommandBatchRunnerTest {
    @Test
    fun executeBatchRunsTasksInOrderAndReturnsAllSuccesses() = runBlocking {
        val executor = RecordingExecutor()
        val runner = RuntimeCommandBatchRunner(RuntimeCommandRunner(executor))
        val rootfsId = RootfsId("ubuntu-noble")
        val report = runner.executeBatch(
            task(rootfsId, "apt", "update"),
            task(rootfsId, "apt", "install", "git"),
            task(rootfsId, "git", "--version"),
        )

        assertTrue(report.isSuccess)
        assertEquals(3, report.completedCount)
        assertEquals(listOf("apt", "apt", "git"), executor.requests.map { it.executable })
        assertEquals(listOf("update", "install", "--version"), executor.requests.map { it.arguments.first() })
    }

    @Test
    fun executeBatchStopsAtFirstNonZeroExitStatus() = runBlocking {
        val executor = RecordingExecutor(failingExecutables = setOf("broken"))
        val runner = RuntimeCommandBatchRunner(RuntimeCommandRunner(executor))
        val rootfsId = RootfsId("debian-bookworm")
        val report = runner.executeBatch(
            task(rootfsId, "prepare"),
            task(rootfsId, "broken"),
            task(rootfsId, "must-not-run"),
        )

        assertFalse(report.isSuccess)
        assertEquals(1, report.completedCount)
        assertEquals("broken", report.failed?.task?.request?.executable)
        assertEquals(listOf("prepare", "broken"), executor.requests.map { it.executable })
    }

    private fun task(rootfsId: RootfsId, executable: String, vararg arguments: String) =
        RuntimeCommandBatchRunner.Task(
            label = executable,
            request = RuntimeCommandRequest(
                rootfsId = rootfsId,
                executable = executable,
                arguments = arguments.toList(),
            ),
        )

    private class RecordingExecutor(
        private val failingExecutables: Set<String> = emptySet(),
    ) : RuntimeCommandExecutor {
        val requests = mutableListOf<RuntimeCommandRequest>()

        override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
            requests += request
            val commandId = RuntimeCommandId("command-${requests.size}")
            val exitStatus = if (request.executable in failingExecutables) 7 else 0
            val result = RuntimeCommandResult(
                commandId = commandId,
                phase = if (exitStatus == 0) RuntimeExecutionPhase.SUCCEEDED else RuntimeExecutionPhase.FAILED,
                exitStatus = exitStatus,
                startedAtEpochMillis = 1L,
                completedAtEpochMillis = 2L,
                stdoutBytes = 0L,
                stderrBytes = 0L,
                outputTruncated = false,
                errorCode = if (exitStatus == 0) null else "TEST_FAILURE",
            )
            return object : RuntimeCommandHandle {
                override val commandId: RuntimeCommandId = commandId
                override val output: Flow<RuntimeOutputEvent> = emptyFlow()
                override val result: Flow<RuntimeCommandResult> = flowOf(result)
                override suspend fun cancel() = Unit
            }
        }

        override suspend fun cancel(commandId: RuntimeCommandId) = Unit
        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> = emptyFlow()
        override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> = emptyFlow()
    }
}
