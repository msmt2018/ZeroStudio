package com.zerostudio.idea.terminal.runtime.pty

import com.zerostudio.idea.terminal.runtime.api.PtyEvent
import com.zerostudio.idea.terminal.runtime.api.PtySize
import com.zerostudio.idea.terminal.runtime.api.RuntimePtyController
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSignal
import com.zerostudio.idea.terminal.runtime.session.LinuxProcessIdentity
import com.zerostudio.idea.terminal.runtime.session.RuntimePtySessionProcess
import com.zerostudio.idea.terminal.runtime.session.RuntimePtySessionProvider
import com.zerostudio.idea.terminal.runtime.session.RuntimeSessionProcessEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Closeable

@OptIn(ExperimentalCoroutinesApi::class)
class RuntimePtyControllerImplTest {
    @Test
    fun outputIsSequencedAndReplayedAfterClientDetach() = runTest {
        val process = FakePtyProcess()
        val provider = FakePtyProvider(process)
        val controller = RuntimePtyControllerImpl(provider, StandardTestDispatcher(testScheduler))
        val sessionId = RuntimeSessionId("pty-replay")
        val firstHandle = controller.attach(sessionId, 0L)
        advanceUntilIdle()

        process.emit(byteArrayOf(1, 2, 3))
        advanceUntilIdle()
        firstHandle.detach()

        val secondHandle = controller.attach(sessionId, 0L)
        advanceUntilIdle()
        val replayed = secondHandle.events.first { it is PtyEvent.Output } as PtyEvent.Output

        assertEquals(1L, replayed.sequence)
        assertTrue(replayed.bytes.contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals(0, provider.cancelCount)
        controller.close()
    }

    @Test
    fun oldOutputCursorReceivesGapWhenBoundedHistoryHasAdvanced() = runTest {
        val process = FakePtyProcess()
        val controller = RuntimePtyControllerImpl(
            FakePtyProvider(process),
            StandardTestDispatcher(testScheduler),
        )
        val sessionId = RuntimeSessionId("pty-gap")
        val initial = controller.attach(sessionId, 0L)
        advanceUntilIdle()
        initial.detach()

        repeat(513) { index ->
            process.emit(byteArrayOf(index.toByte()))
        }
        advanceUntilIdle()

        val restored = controller.attach(sessionId, 0L)
        advanceUntilIdle()
        val gap = restored.events.first { it is PtyEvent.OutputGap } as PtyEvent.OutputGap

        assertEquals(2L, gap.firstAvailableSequence)
        controller.close()
    }

    @Test
    fun detachDisablesInputWithoutCancellingServiceOwnedProcess() = runTest {
        val process = FakePtyProcess()
        val provider = FakePtyProvider(process)
        val controller = RuntimePtyControllerImpl(provider, StandardTestDispatcher(testScheduler))
        val handle = controller.attach(RuntimeSessionId("pty-detach"), 0L)
        advanceUntilIdle()

        handle.detach()
        var rejected = false
        try {
            handle.write(byteArrayOf(65))
        } catch (_: IllegalStateException) {
            rejected = true
        }

        assertTrue(rejected)
        assertEquals(0, provider.cancelCount)
        controller.close()
    }

    @Test
    fun resizeAndSignalAreForwardedToTheRunningProcess() = runTest {
        val process = FakePtyProcess()
        val controller = RuntimePtyControllerImpl(
            FakePtyProvider(process),
            StandardTestDispatcher(testScheduler),
        )
        val handle = controller.attach(RuntimeSessionId("pty-control"), 0L)
        advanceUntilIdle()

        handle.resize(PtySize(rows = 40, columns = 120, pixelWidth = 960, pixelHeight = 640))
        handle.signal(RuntimeSignal.INT)

        assertEquals(PtySize(40, 120, 960, 640), process.lastSize)
        assertEquals(RuntimeSignal.INT, process.lastSignal)
        controller.close()
    }

    private class FakePtyProvider(
        private val process: FakePtyProcess,
    ) : RuntimePtySessionProvider {
        private var controller: RuntimePtyController? = null
        var cancelCount: Int = 0
            private set

        override fun bindPtyController(controller: RuntimePtyController) {
            check(this.controller == null || this.controller === controller)
            this.controller = controller
        }

        override suspend fun requirePtyProcess(sessionId: RuntimeSessionId): RuntimePtySessionProcess = process

        override suspend fun cancelFromPtyController(sessionId: RuntimeSessionId) {
            cancelCount += 1
        }
    }

    private class FakePtyProcess : RuntimePtySessionProcess {
        private val mutableEvents = MutableSharedFlow<RuntimeSessionProcessEvent>(extraBufferCapacity = 2_048)
        override val events = mutableEvents
        override val identity = LinuxProcessIdentity(
            processId = 101,
            parentProcessId = 1,
            processGroupId = 101,
            startTimeTicks = 999L,
        )
        var lastSize: PtySize? = null
            private set
        var lastSignal: RuntimeSignal? = null
            private set

        suspend fun emit(bytes: ByteArray) {
            mutableEvents.emit(RuntimeSessionProcessEvent.Output(bytes))
        }

        override suspend fun write(bytes: ByteArray) = Unit

        override suspend fun resize(rows: Int, columns: Int, pixelWidth: Int, pixelHeight: Int) {
            lastSize = PtySize(rows, columns, pixelWidth, pixelHeight)
        }

        override suspend fun signal(signal: RuntimeSignal) {
            lastSignal = signal
        }

        override suspend fun awaitExit(): Int = 0

        override suspend fun terminate(graceful: Boolean) = Unit

        override fun close() = Unit
    }
}
