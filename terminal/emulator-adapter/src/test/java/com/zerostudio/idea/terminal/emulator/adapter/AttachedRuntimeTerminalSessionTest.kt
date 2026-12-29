package com.zerostudio.idea.terminal.emulator.adapter

import com.zerostudio.idea.terminal.terminal.TerminalSession
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.mock
import java.util.concurrent.atomic.AtomicInteger

class AttachedRuntimeTerminalSessionTest {
    @Test
    fun closeDetachesWithoutTerminatingTheRuntimeSession() {
        val detached = AtomicInteger()
        val terminated = AtomicInteger()
        val session = AttachedRuntimeTerminalSession(
            sessionId = "runtime-session-1",
            processId = 101,
            processGroupId = 101,
            terminalSession = mock<TerminalSession>(),
            detachAction = { detached.incrementAndGet() },
            detachAndJoinAction = { detached.incrementAndGet() },
            terminateAction = { terminated.incrementAndGet() },
        )

        session.close()

        assertEquals(1, detached.get())
        assertEquals(0, terminated.get())
    }

    @Test
    fun explicitTerminationUsesTheRuntimeTerminationAction() = runBlocking {
        val detached = AtomicInteger()
        val terminated = AtomicInteger()
        val session = AttachedRuntimeTerminalSession(
            sessionId = "runtime-session-2",
            processId = 202,
            processGroupId = 202,
            terminalSession = mock<TerminalSession>(),
            detachAction = { detached.incrementAndGet() },
            detachAndJoinAction = { detached.incrementAndGet() },
            terminateAction = { terminated.incrementAndGet() },
        )

        session.terminateAndJoin()

        assertEquals(0, detached.get())
        assertEquals(1, terminated.get())
    }

    @Test
    fun joinedDetachDoesNotRequestRemoteTermination() = runBlocking {
        val detached = AtomicInteger()
        val terminated = AtomicInteger()
        val session = AttachedRuntimeTerminalSession(
            sessionId = "runtime-session-3",
            processId = 303,
            processGroupId = 303,
            terminalSession = mock<TerminalSession>(),
            detachAction = { detached.incrementAndGet() },
            detachAndJoinAction = { detached.incrementAndGet() },
            terminateAction = { terminated.incrementAndGet() },
        )

        session.detachAndJoin()

        assertEquals(1, detached.get())
        assertEquals(0, terminated.get())
    }
}
