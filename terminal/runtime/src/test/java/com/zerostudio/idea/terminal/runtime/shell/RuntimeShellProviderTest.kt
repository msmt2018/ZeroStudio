package com.zerostudio.idea.terminal.runtime.shell

import com.zerostudio.idea.terminal.runtime.client.TerminalRuntimeEvent
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartRequest
import com.zerostudio.idea.terminal.runtime.client.TerminalSessionStartResult
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeShellProviderTest {
    @Test
    fun opensInteractiveSessionThroughRuntimeTransport() = runTest {
        val transport = FakeTransport()
        val provider = RuntimeShellProvider(transport)

        val session = provider.open(
            RuntimeShellRequest(
                rootfsId = RootfsId("ubuntu"),
                shellExecutable = "/bin/bash",
                loginShell = true,
                workingDirectory = "/workspace",
                environment = mapOf("TERM" to "xterm-256color"),
                backendId = "proot",
                sessionId = "shell-1",
            ),
        )

        assertEquals("shell-1", session.sessionId)
        assertEquals(listOf("/bin/bash", "-l"), transport.started?.guestCommand)
        assertEquals("/workspace", transport.started?.workingDirectory)
        assertEquals(listOf("TERM=xterm-256color"), transport.started?.environment)
        assertTrue(transport.subscribed)
    }

    @Test
    fun forwardsInputResizeAndSignalAndStopsSession() = runTest {
        val transport = FakeTransport()
        val session = RuntimeShellProvider(transport).open(
            RuntimeShellRequest(rootfsId = RootfsId("ubuntu"), sessionId = "shell-2"),
        )

        session.write("pwd\n".toByteArray())
        session.resize(rows = 40, columns = 120)
        session.signal(2)
        session.stop()

        assertEquals("shell-2", transport.lastInputSession)
        assertEquals("pwd\n", transport.input?.decodeToString())
        assertEquals(40 to 120, transport.lastSize)
        assertEquals(2, transport.lastSignal)
        assertTrue(transport.stopped)
        assertTrue(transport.released)
    }

    @Test
    fun failedStartReleasesPreRegisteredSessionEventStream() = runTest {
        val transport = FakeTransport(failStart = true)

        val result = runCatching {
            RuntimeShellProvider(transport).open(
                RuntimeShellRequest(rootfsId = RootfsId("ubuntu"), sessionId = "shell-start-failure"),
            )
        }

        assertTrue(result.isFailure)
        assertTrue(transport.released)
        assertFalse(transport.stopped)
    }

    @Test
    fun failedSubscriptionStopsPartiallyCreatedSession() = runTest {
        val transport = FakeTransport(failSubscribe = true)

        val result = runCatching {
            RuntimeShellProvider(transport).open(
                RuntimeShellRequest(rootfsId = RootfsId("ubuntu"), sessionId = "shell-3"),
            )
        }

        assertTrue(result.isFailure)
        assertTrue(transport.stopped)
        assertTrue(transport.released)
    }

    @Test
    fun closeSchedulesServiceSideStop() = runTest {
        val transport = FakeTransport()
        val session = RuntimeShellProvider(
            transport,
            closeDispatcher = kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        ).open(
            RuntimeShellRequest(rootfsId = RootfsId("ubuntu"), sessionId = "shell-4"),
        )

        session.close()

        runCurrent()
        assertTrue(transport.stopped)
        assertTrue(transport.released)
        assertFalse(transport.inputWritten)
    }

    private class FakeTransport(
        private val failSubscribe: Boolean = false,
        private val failStart: Boolean = false,
    ) : RuntimeShellTransport {
        var started: TerminalSessionStartRequest? = null
        var subscribed = false
        var stopped = false
        var released = false
        var inputWritten = false
        var input: ByteArray? = null
        var lastInputSession: String? = null
        var lastSize: Pair<Int, Int>? = null
        var lastSignal: Int? = null

        override suspend fun start(request: TerminalSessionStartRequest): TerminalSessionStartResult {
            if (failStart) error("start failed")
            started = request
            return TerminalSessionStartResult(request.sessionId, 100, 100)
        }

        override suspend fun subscribe(sessionId: String) {
            if (failSubscribe) error("subscribe failed")
            subscribed = true
        }

        override fun observe(sessionId: String): Flow<TerminalRuntimeEvent> = emptyFlow()

        override suspend fun write(sessionId: String, bytes: ByteArray) {
            inputWritten = true
            lastInputSession = sessionId
            input = bytes
        }

        override suspend fun resize(
            sessionId: String,
            rows: Int,
            columns: Int,
            cellWidthPixels: Int,
            cellHeightPixels: Int,
        ) {
            lastSize = rows to columns
        }

        override suspend fun signal(sessionId: String, signal: Int) {
            lastSignal = signal
        }

        override suspend fun stop(sessionId: String) {
            stopped = true
        }

        override fun release(sessionId: String) {
            released = true
        }
    }
}
