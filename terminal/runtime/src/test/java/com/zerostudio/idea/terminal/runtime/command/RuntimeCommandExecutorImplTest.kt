package com.zerostudio.idea.terminal.runtime.command

import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.api.RuntimeResourcePolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class RuntimeCommandExecutorImplTest {
    @Test
    fun executePreservesPreallocatedCommandIdForScopedAuthorization() = runTest {
        val coordinator = FakeCoordinator()
        val executor = RuntimeCommandExecutorImpl(
            coordinator,
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        val expectedId = RuntimeCommandId("authorized-command")
        val handle = executor.execute(
            RuntimeCommandRequest(
                rootfsId = RootfsId("ubuntu"),
                executable = "/bin/true",
                commandId = expectedId,
            ),
        )

        assertEquals(expectedId, handle.commandId)
        assertEquals(expectedId, coordinator.process.commandId)
        executor.cancel(expectedId)
        runCurrent()
        assertTrue(coordinator.process.closed)
    }

    @Test
    fun successCollectsSeparateStreamsAndClosesStdin() = runTest {
        val coordinator = FakeCoordinator()
        val executor = RuntimeCommandExecutorImpl(coordinator, dispatcher = StandardTestDispatcher(testScheduler))
        val handle = executor.execute(
            RuntimeCommandRequest(
                rootfsId = RootfsId("ubuntu"),
                executable = "/usr/bin/printf",
                stdin = byteArrayOf(1, 2, 3),
                resourcePolicy = RuntimeResourcePolicy(maxExecutionDurationMillis = 5_000L),
            ),
        )
        val process = coordinator.process
        runCurrent()
        assertEquals(listOf<Byte>(1, 2, 3), process.stdin.toList())
        assertTrue(process.stdinClosed)
        process.outputBus.send(RuntimeCommandProcessOutput(RuntimeOutputStream.STDOUT, "out".toByteArray()))
        process.outputBus.send(RuntimeCommandProcessOutput(RuntimeOutputStream.STDERR, "err".toByteArray()))
        runCurrent()
        process.exit.complete(0)
        val result = handle.result.first()
        assertEquals(RuntimeExecutionPhase.SUCCEEDED, result.phase)
        assertEquals(3L, result.stdoutBytes)
        assertEquals(3L, result.stderrBytes)
        assertEquals(0, result.exitStatus)
        assertTrue(process.closed)
    }

    @Test
    fun outputQuotaTerminatesCommandAndMarksResultTruncated() = runTest {
        val coordinator = FakeCoordinator()
        val executor = RuntimeCommandExecutorImpl(coordinator, dispatcher = StandardTestDispatcher(testScheduler))
        val handle = executor.execute(
            RuntimeCommandRequest(
                rootfsId = RootfsId("ubuntu"),
                executable = "/usr/bin/cat",
                outputQuotaBytes = 2L,
                resourcePolicy = RuntimeResourcePolicy(maxOutputBytes = 16L, maxExecutionDurationMillis = 5_000L),
            ),
        )
        coordinator.process.outputBus.send(
            RuntimeCommandProcessOutput(RuntimeOutputStream.STDOUT, "four".toByteArray()),
        )
        runCurrent()
        val result = handle.result.first()
        assertEquals(RuntimeExecutionPhase.FAILED, result.phase)
        assertEquals(2L, result.stdoutBytes)
        assertTrue(result.outputTruncated)
        assertTrue(coordinator.process.forceTerminated)
    }

    @Test
    fun executionTimeoutTerminatesAndReturnsTimedOutResult() = runTest {
        val coordinator = FakeCoordinator()
        val executor = RuntimeCommandExecutorImpl(coordinator, dispatcher = StandardTestDispatcher(testScheduler))
        val handle = executor.execute(
            RuntimeCommandRequest(
                rootfsId = RootfsId("ubuntu"),
                executable = "/usr/bin/sleep",
                timeoutMillis = 10L,
                resourcePolicy = RuntimeResourcePolicy(maxExecutionDurationMillis = 100L),
            ),
        )
        runCurrent()
        advanceTimeBy(11L)
        runCurrent()
        val result = handle.result.first()
        assertEquals(RuntimeExecutionPhase.TIMED_OUT, result.phase)
        assertEquals("COMMAND_TIMEOUT", result.errorCode)
        assertTrue(coordinator.process.forceTerminated)
    }

    @Test
    fun shutdownWaitsForSupervisorOwnedProcessCleanup() = runTest {
        val coordinator = FakeCoordinator()
        val executor = RuntimeCommandExecutorImpl(
            coordinator,
            dispatcher = StandardTestDispatcher(testScheduler),
        )
        executor.execute(
            RuntimeCommandRequest(
                rootfsId = RootfsId("ubuntu"),
                executable = "/usr/bin/sleep",
                resourcePolicy = RuntimeResourcePolicy(maxExecutionDurationMillis = 5_000L),
            ),
        )
        runCurrent()

        val drained = executor.shutdown(timeoutMillis = 1_000L)

        assertTrue(drained)
        assertTrue(coordinator.process.forceTerminated)
        assertTrue(coordinator.process.closed)
    }

    private class FakeCoordinator : RuntimeCommandExecutionCoordinator {
        lateinit var process: FakeLease

        override suspend fun start(
            commandId: RuntimeCommandId,
            request: RuntimeCommandRequest,
        ): RuntimeCommandProcessLease {
            process = FakeLease(commandId)
            return process
        }

        override suspend fun cancel(commandId: RuntimeCommandId) {
            process.terminate(graceful = false)
        }
    }

    private class FakeLease(
        override val commandId: RuntimeCommandId,
    ) : RuntimeCommandProcessLease {
        val outputBus = Channel<RuntimeCommandProcessOutput>(capacity = 16)
        override val output: Flow<RuntimeCommandProcessOutput> = outputBus.receiveAsFlow()
        val exit = CompletableDeferred<Int>()
        val stdin = ArrayList<Byte>()
        var stdinClosed = false
        var closed = false
        var forceTerminated = false

        override suspend fun writeStdin(bytes: ByteArray) {
            stdin.addAll(bytes.toList())
        }

        override suspend fun closeStdin() {
            stdinClosed = true
        }

        override suspend fun awaitExit(): Int {
            val status = exit.await()
            outputBus.close()
            return status
        }

        override suspend fun terminate(graceful: Boolean) {
            if (!graceful) forceTerminated = true
            exit.complete(if (graceful) 143 else 137)
        }

        override suspend fun close() {
            closed = true
            outputBus.close()
        }
    }
}
