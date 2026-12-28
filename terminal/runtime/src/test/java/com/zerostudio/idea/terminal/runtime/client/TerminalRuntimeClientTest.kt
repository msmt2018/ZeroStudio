package com.zerostudio.idea.terminal.runtime.client

import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import android.os.Messenger
import com.zerostudio.idea.terminal.runtime.ipc.RuntimeIpcProtocol
import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandId
import com.zerostudio.idea.terminal.runtime.api.RuntimeExecutionPhase
import com.zerostudio.idea.terminal.runtime.api.RuntimeOutputStream
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlinx.coroutines.withContext
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TerminalRuntimeClientTest {
    @Test
    fun commandOutputStreamCompletesAfterOrderedCommandResult() = runBlocking {
        val client = newClient()
        val commandId = RuntimeCommandId("command-stream-test")
        val outputFlow = client.observeCommandOutput(commandId)
        val collected = async { outputFlow.toList() }

        client.dispatchIncomingMessage(
            Message.obtain(null, RuntimeIpcProtocol.MSG_COMMAND_OUTPUT).apply {
                data = Bundle().apply {
                    putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandId.value)
                    putLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, 0L)
                    putString(RuntimeIpcProtocol.KEY_OUTPUT_STREAM, RuntimeOutputStream.STDOUT.name)
                    putByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES, byteArrayOf(1, 2, 3))
                    putLong(RuntimeIpcProtocol.KEY_TIMESTAMP, 1L)
                }
            },
        )
        client.dispatchIncomingMessage(
            Message.obtain(null, RuntimeIpcProtocol.MSG_COMMAND_RESULT).apply {
                data = Bundle().apply {
                    putString(RuntimeIpcProtocol.KEY_COMMAND_ID, commandId.value)
                    putString(RuntimeIpcProtocol.KEY_EXECUTION_PHASE, RuntimeExecutionPhase.SUCCEEDED.name)
                    putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, 0)
                    putLong(RuntimeIpcProtocol.KEY_STDOUT_BYTES, 3L)
                    putLong(RuntimeIpcProtocol.KEY_STDERR_BYTES, 0L)
                    putBoolean(RuntimeIpcProtocol.KEY_OUTPUT_TRUNCATED, false)
                    putLong(RuntimeIpcProtocol.KEY_COMPLETED_AT, 2L)
                }
            },
        )

        val output = withTimeout(TEST_TIMEOUT_MILLIS) { collected.await() }
        assertEquals(1, output.size)
        assertEquals(0L, output.single().sequence)
        assertTrue(output.single().bytes.contentEquals(byteArrayOf(1, 2, 3)))
        client.close()
    }

    @Test
    fun sessionEventsAreBroadcastToAllCollectors() = runBlocking {
        val client = newClient()
        val first = async(start = CoroutineStart.UNDISPATCHED) {
            (client.observeSessionEvents(SESSION_ID).first() as TerminalRuntimeEvent.Output).also {
                it.bytes[0] = 99
            }
        }
        val second = async(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents(SESSION_ID).first() as TerminalRuntimeEvent.Output
        }

        client.dispatchIncomingMessage(outputMessage(SESSION_ID, 1L, byteArrayOf(1, 2, 3)))

        val firstEvent = withTimeout(TEST_TIMEOUT_MILLIS) { first.await() }
        val secondEvent = withTimeout(TEST_TIMEOUT_MILLIS) { second.await() }
        assertEquals(SESSION_ID, firstEvent.sessionId)
        assertEquals(SESSION_ID, secondEvent.sessionId)
        assertEquals(1L, firstEvent.sequence)
        assertEquals(1L, secondEvent.sequence)
        assertTrue(firstEvent.bytes.contentEquals(byteArrayOf(99, 2, 3)))
        assertTrue(secondEvent.bytes.contentEquals(byteArrayOf(1, 2, 3)))
        client.close()
    }

    @Test
    fun clientRoutesSessionLifecycleMessagesThroughSharedFlowEventCore() = runBlocking {
        val client = newClient()
        val lifecycleEvents = async(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionDomainEvents(SESSION_ID).take(2).toList()
        }
        yield()

        client.dispatchIncomingMessage(
            Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_STATE).apply {
                data = Bundle().apply {
                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, SESSION_ID)
                    putString(RuntimeIpcProtocol.KEY_PHASE, TerminalSessionPhase.RUNNING.name)
                    putLong(RuntimeIpcProtocol.KEY_REVISION, 3L)
                    putInt(RuntimeIpcProtocol.KEY_PROCESS_ID, 321)
                    putInt(RuntimeIpcProtocol.KEY_PROCESS_GROUP_ID, 321)
                }
            },
        )
        client.dispatchIncomingMessage(
            Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_EXITED).apply {
                data = Bundle().apply {
                    putString(RuntimeIpcProtocol.KEY_SESSION_ID, SESSION_ID)
                    putInt(RuntimeIpcProtocol.KEY_EXIT_CODE, 0)
                }
            },
        )

        val events = withTimeout(TEST_TIMEOUT_MILLIS) { lifecycleEvents.await() }
        assertEquals(2, events.size)
        assertTrue(events[0].payload is com.zerostudio.idea.terminal.runtime.events.TerminalRuntimeDomainEvent.StateChanged)
        assertTrue(events[1].payload is com.zerostudio.idea.terminal.runtime.events.TerminalRuntimeDomainEvent.Exited)
        assertEquals(0L, events[0].metadata.sequence?.value)
        assertEquals(1L, events[1].metadata.sequence?.value)
        client.close()
    }

    @Test
    fun sessionStreamReplaysEventsReceivedBeforeCollection() = runBlocking {
        val client = newClient()
        client.observeSessionEvents(SESSION_ID)
        client.dispatchIncomingMessage(outputMessage(SESSION_ID, 4L, byteArrayOf(4)))

        val replayed = withTimeout(TEST_TIMEOUT_MILLIS) {
            client.observeSessionEvents(SESSION_ID).first()
        } as TerminalRuntimeEvent.Output

        assertEquals(4L, replayed.sequence)
        assertTrue(replayed.bytes.contentEquals(byteArrayOf(4)))
        client.close()
    }

    @Test
    fun replayOverflowIsReportedAsAnOutputGap() = runBlocking {
        val client = newClient()
        client.observeSessionEvents(SESSION_ID)
        for (sequence in 1L..18L) {
            client.dispatchIncomingMessage(
                outputMessage(SESSION_ID, sequence, byteArrayOf(sequence.toByte())),
            )
        }

        val replay = withTimeout(TEST_TIMEOUT_MILLIS) {
            client.observeSessionEvents(SESSION_ID).take(2).toList()
        }
        val gap = replay[0] as TerminalRuntimeEvent.OutputGap
        val firstAvailable = replay[1] as TerminalRuntimeEvent.Output

        assertEquals(3L, gap.firstAvailableSequence)
        assertEquals(3L, firstAvailable.sequence)
        client.close()
    }

    @Test
    fun slowSessionCollectorAppliesBackpressureInsteadOfDroppingOutput() = runBlocking {
        val client = newClient()
        val firstReceived = CompletableDeferred<Unit>()
        val releaseCollector = CompletableDeferred<Unit>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents(SESSION_ID).collect { event ->
                if (event is TerminalRuntimeEvent.Output && event.sequence == 1L) {
                    firstReceived.complete(Unit)
                    releaseCollector.await()
                }
            }
        }

        client.dispatchIncomingMessage(outputMessage(SESSION_ID, 1L, byteArrayOf(1)))
        withTimeout(TEST_TIMEOUT_MILLIS) { firstReceived.await() }

        val finalDispatchAttempted = CompletableDeferred<Unit>()
        val dispatchJob = async(Dispatchers.Default) {
            for (sequence in 2L..18L) {
                if (sequence == 18L) finalDispatchAttempted.complete(Unit)
                client.dispatchIncomingMessage(outputMessage(SESSION_ID, sequence, byteArrayOf(sequence.toByte())))
            }
        }
        finalDispatchAttempted.await()
        assertNull(
            "IPC dispatch must wait when the session collector exhausts replay capacity",
            withTimeoutOrNull(100L) { dispatchJob.await() },
        )

        releaseCollector.complete(Unit)
        withTimeout(TEST_TIMEOUT_MILLIS) { dispatchJob.await() }
        collector.cancelAndJoin()
        client.close()
    }

    @Test
    fun releaseRefusesActiveCollectorsAndSucceedsAfterTheyStop() = runBlocking {
        val client = newClient()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents(SESSION_ID).collect { }
        }

        assertFalse(client.releaseSessionEvents(SESSION_ID))
        collector.cancelAndJoin()
        assertTrue(client.releaseSessionEvents(SESSION_ID))
        client.close()
    }

    @Test
    fun retainedFlowLimitNeverEvictsAnActiveSession() = runBlocking {
        val client = newClient()
        val firstEvent = CompletableDeferred<TerminalRuntimeEvent>()
        val collectors = ArrayList<kotlinx.coroutines.Job>(MAX_RETAINED_SESSION_FLOWS)
        collectors += launch(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents("session-0").collect { firstEvent.complete(it) }
        }
        for (index in 1 until MAX_RETAINED_SESSION_FLOWS) {
            collectors += launch(start = CoroutineStart.UNDISPATCHED) {
                client.observeSessionEvents("session-$index").collect { }
            }
        }

        val rejected = runCatching {
            client.observeSessionEvents("session-over-limit")
        }.exceptionOrNull()
        assertTrue(rejected is IllegalStateException)

        client.dispatchIncomingMessage(outputMessage("session-0", 1L, byteArrayOf(9)))
        val received = withTimeout(TEST_TIMEOUT_MILLIS) { firstEvent.await() } as TerminalRuntimeEvent.Output
        assertTrue(received.bytes.contentEquals(byteArrayOf(9)))

        collectors.forEach { it.cancelAndJoin() }
        assertTrue(client.releaseSessionEvents("session-0"))
        client.close()
    }

    @Test
    fun reconnectResubscribesFromLastReceivedSequenceAndPreservesReplay() = runBlocking {
        val client = newClient()
        client.observeSessionEvents(SESSION_ID)
        client.dispatchIncomingMessage(outputMessage(SESSION_ID, 5L, byteArrayOf(5)))
        client.handleServiceDisconnected()

        val serverThread = HandlerThread("terminal-runtime-client-test-server").apply { start() }
        val requests = LinkedBlockingQueue<Message>()
        val serverMessenger = Messenger(object : Handler(serverThread.looper) {
            override fun handleMessage(message: Message) {
                requests.offer(Message.obtain(message))
            }
        })

        client.handleServiceConnected(serverMessenger.binder)
        val subscription = withContext(Dispatchers.IO) {
            requests.poll(TEST_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)
        } ?: error("Runtime client did not restore the session subscription")

        assertEquals(RuntimeIpcProtocol.MSG_SUBSCRIBE_SESSION, subscription.what)
        assertEquals(SESSION_ID, subscription.data.getString(RuntimeIpcProtocol.KEY_SESSION_ID))
        assertEquals(5L, subscription.data.getLong(RuntimeIpcProtocol.KEY_LAST_OUTPUT_SEQUENCE))

        val replayed = withTimeout(TEST_TIMEOUT_MILLIS) {
            client.observeSessionEvents(SESSION_ID).first()
        } as TerminalRuntimeEvent.Output
        assertEquals(5L, replayed.sequence)

        client.close()
        serverThread.quitSafely()
        Unit
    }

    @Test
    fun closingClientCompletesActiveSessionCollectorsWithoutCancellingOwnerJobs() = runBlocking {
        val client = newClient()
        val completed = CompletableDeferred<Unit>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents(SESSION_ID).collect { }
            completed.complete(Unit)
        }

        yield()
        client.close()

        withTimeout(TEST_TIMEOUT_MILLIS) { completed.await() }
        collector.join()
        assertTrue(collector.isCompleted)
        assertFalse(collector.isCancelled)
    }

    @Test
    fun concurrentSessionReleaseAndClientCloseDoNotRaceCollectorFinalization() = runBlocking {
        val client = newClient()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            client.observeSessionEvents(SESSION_ID).collect { }
        }
        yield()

        val releases = async(Dispatchers.Default) {
            repeat(32) {
                client.releaseSessionEvents(SESSION_ID)
                Thread.yield()
            }
        }
        client.close()

        collector.join()
        withTimeout(TEST_TIMEOUT_MILLIS) { releases.await() }
        assertTrue(collector.isCompleted)
        assertFalse(collector.isCancelled)
    }

    @Test
    fun closingClientCompletesSessionStreamsAndRejectsNewSubscriptions() = runBlocking {
        val client = newClient()
        val flow = client.observeSessionEvents(SESSION_ID)
        client.close()

        flow.collect { }
        assertTrue(runCatching { client.observeSessionEvents("after-close") }.isFailure)
    }

    private fun newClient(): TerminalRuntimeClient =
        TerminalRuntimeClient(RuntimeEnvironment.getApplication())

    private fun outputMessage(sessionId: String, sequence: Long, bytes: ByteArray): Message =
        Message.obtain(null, RuntimeIpcProtocol.MSG_SESSION_OUTPUT).apply {
            data = Bundle().apply {
                putString(RuntimeIpcProtocol.KEY_SESSION_ID, sessionId)
                putLong(RuntimeIpcProtocol.KEY_OUTPUT_SEQUENCE, sequence)
                putByteArray(RuntimeIpcProtocol.KEY_OUTPUT_BYTES, bytes)
            }
        }

    private companion object {
        const val SESSION_ID = "terminal-session-test"
        const val MAX_RETAINED_SESSION_FLOWS = 64
        const val TEST_TIMEOUT_MILLIS = 3_000L
    }
}
