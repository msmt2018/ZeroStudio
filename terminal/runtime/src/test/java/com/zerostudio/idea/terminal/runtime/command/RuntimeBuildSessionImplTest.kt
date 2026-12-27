package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandExecutor
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandHandle
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandResult
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputEvent
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeBuildSessionImplTest {
    @Test
    fun executesTasksSequentiallyAndCompletesBuild() = runTest {
        val rootfsId = RootfsId("ubuntu")
        val executor = FakeCommandExecutor(listOf(RuntimeExecutionPhase.SUCCEEDED, RuntimeExecutionPhase.SUCCEEDED))
        val build = RuntimeBuildSessionImpl(
            rootfsId = rootfsId,
            commandExecutor = executor,
            dispatcher = StandardTestDispatcher(testScheduler),
            clock = { 100L },
            buildId = "build-1",
        )

        val result = build.run(
            listOf(
                RuntimeBuildTask("configure", request(rootfsId, "/usr/bin/cmake")),
                RuntimeBuildTask("compile", request(rootfsId, "/usr/bin/ninja")),
            ),
        )

        assertEquals(RuntimeBuildPhase.SUCCEEDED, result.phase)
        assertEquals(
            listOf(RuntimeBuildTaskPhase.SUCCEEDED, RuntimeBuildTaskPhase.SUCCEEDED),
            result.tasks.map(RuntimeBuildTaskSnapshot::phase),
        )
        assertEquals(2, executor.executed.size)
        assertEquals(100L, result.completedAtEpochMillis)
    }

    @Test
    fun failedTaskStopsBuildAndMarksRemainingTasksSkipped() = runTest {
        val rootfsId = RootfsId("ubuntu")
        val executor = FakeCommandExecutor(
            listOf(RuntimeExecutionPhase.SUCCEEDED, RuntimeExecutionPhase.FAILED, RuntimeExecutionPhase.SUCCEEDED),
        )
        val build = RuntimeBuildSessionImpl(
            rootfsId,
            executor,
            dispatcher = StandardTestDispatcher(testScheduler),
            buildId = "build-failure",
        )

        val result = build.run(
            listOf(
                RuntimeBuildTask("configure", request(rootfsId, "/usr/bin/cmake")),
                RuntimeBuildTask("compile", request(rootfsId, "/usr/bin/ninja")),
                RuntimeBuildTask("package", request(rootfsId, "/usr/bin/tar")),
            ),
        )

        assertEquals(RuntimeBuildPhase.FAILED, result.phase)
        assertEquals(
            listOf(
                RuntimeBuildTaskPhase.SUCCEEDED,
                RuntimeBuildTaskPhase.FAILED,
                RuntimeBuildTaskPhase.SKIPPED,
            ),
            result.tasks.map(RuntimeBuildTaskSnapshot::phase),
        )
        assertEquals(2, executor.executed.size)
    }

    @Test
    fun timeoutFailsBuildRatherThanReportingUserCancellation() = runTest {
        val rootfsId = RootfsId("ubuntu")
        val executor = FakeCommandExecutor(listOf(RuntimeExecutionPhase.TIMED_OUT))
        val build = RuntimeBuildSessionImpl(rootfsId, executor, dispatcher = StandardTestDispatcher(testScheduler))

        val result = build.run(listOf(RuntimeBuildTask("compile", request(rootfsId, "/usr/bin/ninja"))))

        assertEquals(RuntimeBuildPhase.FAILED, result.phase)
        assertEquals(RuntimeBuildTaskPhase.FAILED, result.tasks.single().phase)
    }

    @Test
    fun rejectsTasksFromDifferentRootfsBeforeStartingAnyCommand() = runTest {
        val executor = FakeCommandExecutor(emptyList())
        val build = RuntimeBuildSessionImpl(
            RootfsId("ubuntu"),
            executor,
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        val result = runCatching {
            build.run(listOf(RuntimeBuildTask("compile", request(RootfsId("debian"), "/usr/bin/ninja"))))
        }

        assertTrue(result.isFailure)
        assertTrue(executor.executed.isEmpty())
        assertEquals(RuntimeBuildPhase.CREATED, build.snapshot.value.phase)
    }

    @Test
    fun closeCancelsActiveCommandWithoutCancellingCallingCoroutine() = runTest {
        val rootfsId = RootfsId("ubuntu")
        val executor = BlockingCommandExecutor()
        val build = RuntimeBuildSessionImpl(
            rootfsId = rootfsId,
            commandExecutor = executor,
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val closer = launch {
            yield()
            build.close()
        }

        val result = build.run(listOf(RuntimeBuildTask("compile", request(rootfsId, "/usr/bin/ninja"))))
        closer.join()

        assertEquals(RuntimeBuildPhase.CANCELLED, result.phase)
        assertTrue(executor.cancelled)
        assertTrue(currentCoroutineContext().isActive)
    }

    private fun request(rootfsId: RootfsId, executable: String) =
        RuntimeCommandRequest(rootfsId = rootfsId, executable = executable)

    private class FakeCommandExecutor(
        phases: List<RuntimeExecutionPhase>,
    ) : RuntimeCommandExecutor {
        private val results = phases.toMutableList()
        val executed = ArrayList<RuntimeCommandRequest>()

        override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle {
            executed += request
            val commandId = RuntimeCommandId("command-${executed.size}")
            val phase = results.removeAt(0)
            return FakeHandle(
                commandId,
                RuntimeCommandResult(
                    commandId = commandId,
                    phase = phase,
                    exitStatus = if (phase == RuntimeExecutionPhase.SUCCEEDED) 0 else 1,
                    startedAtEpochMillis = 1L,
                    completedAtEpochMillis = 2L,
                    stdoutBytes = 0L,
                    stderrBytes = 0L,
                    outputTruncated = false,
                    errorMessage = if (phase == RuntimeExecutionPhase.SUCCEEDED) null else "command failed",
                ),
            )
        }

        override suspend fun cancel(commandId: RuntimeCommandId) = Unit

        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> = emptyFlow()

        override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> = emptyFlow()
    }

    private class BlockingCommandExecutor : RuntimeCommandExecutor {
        private val resultEvents = MutableSharedFlow<RuntimeCommandResult>(replay = 1)
        private val commandId = RuntimeCommandId("blocking-command")
        var cancelled: Boolean = false
            private set

        override suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle =
            object : RuntimeCommandHandle {
                override val commandId: RuntimeCommandId = this@BlockingCommandExecutor.commandId
                override val output: Flow<RuntimeOutputEvent> = emptyFlow()
                override val result: Flow<RuntimeCommandResult> = resultEvents
                override suspend fun cancel() {
                    this@BlockingCommandExecutor.cancel(commandId)
                }
            }

        override suspend fun cancel(commandId: RuntimeCommandId) {
            cancelled = true
            resultEvents.emit(
                RuntimeCommandResult(
                    commandId = commandId,
                    phase = RuntimeExecutionPhase.CANCELLED,
                    exitStatus = null,
                    startedAtEpochMillis = 1L,
                    completedAtEpochMillis = 2L,
                    stdoutBytes = 0L,
                    stderrBytes = 0L,
                    outputTruncated = false,
                    errorMessage = "cancelled by session close",
                ),
            )
        }

        override fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent> = emptyFlow()

        override fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult> = resultEvents
    }

    private class FakeHandle(
        override val commandId: RuntimeCommandId,
        result: RuntimeCommandResult,
    ) : RuntimeCommandHandle {
        override val output: Flow<RuntimeOutputEvent> = flowOf(
            RuntimeOutputEvent(commandId, 0L, RuntimeOutputStream.STDOUT, "ok".toByteArray(), 1L),
        )
        override val result: Flow<RuntimeCommandResult> = flowOf(result)
        override suspend fun cancel() = Unit
    }
}
