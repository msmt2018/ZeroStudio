package com.zerostudio.idea.terminal.runtime.events

import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalRuntimeEventHubTest {
    @Test
    fun broadcastsLifecycleEventToEveryActiveCollectorInTheSameSession() = runBlocking {
        val hub = TerminalRuntimeEventHub()
        val first = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hub.observe(SESSION_ID).first().payload }
        val second = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hub.observe(SESSION_ID).first().payload }
        yield()

        val event = TerminalRuntimeDomainEvent.StateChanged(
            sessionId = SESSION_ID,
            revision = 7L,
            phase = TerminalSessionPhase.RUNNING,
            processId = 123,
            processGroupId = 123,
        )
        val result = hub.publish(SESSION_ID, event)

        assertEquals(DeliveryResult.Accepted(2), result)
        assertEquals(event, withTimeout(TEST_TIMEOUT_MILLIS) { first.await() })
        assertEquals(event, withTimeout(TEST_TIMEOUT_MILLIS) { second.await() })
        hub.close()
    }

    @Test
    fun isolatesDifferentSessionScopes() = runBlocking {
        val hub = TerminalRuntimeEventHub()
        val otherSessionEvent = CompletableDeferred<TerminalRuntimeDomainEvent>()
        val otherCollector = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(OTHER_SESSION_ID).collect { otherSessionEvent.complete(it.payload) }
        }
        val target = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { hub.observe(SESSION_ID).first().payload }
        val event = TerminalRuntimeDomainEvent.Exited(SESSION_ID, 0)
        yield()

        assertEquals(DeliveryResult.Accepted(1), hub.publish(SESSION_ID, event))
        assertEquals(event, withTimeout(TEST_TIMEOUT_MILLIS) { target.await() })
        assertFalse(otherSessionEvent.isCompleted)

        otherCollector.cancelAndJoin()
        hub.close()
    }

    @Test
    fun slowCollectorAppliesSharedBoundedBufferBackpressure() = runBlocking {
        val hub = TerminalRuntimeEventHub(BufferPolicy(capacity = 1))
        val firstEventReceived = CompletableDeferred<Unit>()
        val releaseSlowCollector = CompletableDeferred<Unit>()
        val collector = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(SESSION_ID).collect { envelope ->
                val payload = envelope.payload
                if (payload is TerminalRuntimeDomainEvent.StateChanged &&
                    payload.revision == 1L
                ) {
                    firstEventReceived.complete(Unit)
                    releaseSlowCollector.await()
                }
            }
        }

        yield()
        hub.publish(SESSION_ID, stateEvent(1L))
        withTimeout(TEST_TIMEOUT_MILLIS) { firstEventReceived.await() }
        hub.publish(SESSION_ID, stateEvent(2L))

        val publishAttempted = CompletableDeferred<Unit>()
        val blockedPublish = async {
            publishAttempted.complete(Unit)
            hub.publish(SESSION_ID, stateEvent(3L))
        }
        publishAttempted.await()
        assertNull(
            "Third publish must wait while the shared buffer is full",
            withTimeoutOrNull(100L) { blockedPublish.await() },
        )

        releaseSlowCollector.complete(Unit)
        assertEquals(
            DeliveryResult.Accepted(1),
            withTimeout(TEST_TIMEOUT_MILLIS) { blockedPublish.await() },
        )

        collector.cancelAndJoin()
        assertTrue(hub.release(SESSION_ID))
        hub.close()
    }

    @Test
    fun releaseRefusesToReclaimScopeWhileSubscriptionIsActive() = runBlocking {
        val hub = TerminalRuntimeEventHub()
        val collector = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(SESSION_ID).collect { }
        }
        kotlinx.coroutines.yield()

        assertFalse(hub.release(SESSION_ID))
        collector.cancelAndJoin()
        assertTrue(hub.release(SESSION_ID))
        hub.close()
    }

    @Test
    fun lifecycleSequenceRemainsMonotonicAcrossTemporaryUnsubscription() = runBlocking {
        val hub = TerminalRuntimeEventHub()
        val firstCollector = launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(SESSION_ID).collect { }
        }
        val firstEnvelope = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(SESSION_ID).first()
        }
        yield()
        hub.publish(SESSION_ID, stateEvent(1L))
        assertEquals(0L, withTimeout(TEST_TIMEOUT_MILLIS) { firstEnvelope.await() }.metadata.sequence?.value)
        firstCollector.cancelAndJoin()

        val secondEnvelope = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            hub.observe(SESSION_ID).first()
        }
        yield()
        hub.publish(SESSION_ID, stateEvent(2L))
        assertEquals(1L, withTimeout(TEST_TIMEOUT_MILLIS) { secondEnvelope.await() }.metadata.sequence?.value)
        hub.close()
    }

    @Test
    fun rejectsMismatchedEventSessionIdentity() = runBlocking {
        val hub = TerminalRuntimeEventHub()
        try {
            hub.publish(SESSION_ID, TerminalRuntimeDomainEvent.Exited(OTHER_SESSION_ID, 0))
            throw AssertionError("Expected mismatched session identity to be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message.orEmpty().contains("does not match"))
        } finally {
            hub.close()
        }
    }

    private fun stateEvent(revision: Long) = TerminalRuntimeDomainEvent.StateChanged(
        sessionId = SESSION_ID,
        revision = revision,
        phase = TerminalSessionPhase.RUNNING,
        processId = 123,
        processGroupId = 123,
    )

    private companion object {
        const val SESSION_ID = "session-main"
        const val OTHER_SESSION_ID = "session-other"
        const val TEST_TIMEOUT_MILLIS = 2_000L
    }
}
