package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Caller cancellation must remain cancellation when bus shutdown races with emitter teardown. */
public class InMemoryEventBusCallerCancellationCloseRaceTest {
  private data class RaceEvent(val value: Int) : Event

  @Test
  public fun callerCancellationWinsWhenCloseFollowsCancellationRequest() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy.Rendezvous)
    val topic = EventTopic.of<RaceEvent>("test.bus.caller-cancel-close-race")
    val scopeId = ScopeId("test:caller-cancel-close-race")
    val handlerGate = CompletableDeferred<Unit>()
    val firstHandlerEntered = CompletableDeferred<Unit>()
    val publisherOutcome = CompletableDeferred<Throwable?>()
    val owner = SupervisorJob()
    val scope = kotlinx.coroutines.CoroutineScope(coroutineContext + owner)

    val collector = scope.launch {
      bus.events(topic, scopeId).collect { envelope ->
        if (envelope.payload.value == 1) {
          firstHandlerEntered.complete(Unit)
          handlerGate.await()
        }
      }
    }

    try {
      withTimeout(TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != 1) yield()
      }
      assertEquals(
        DeliveryResult.Accepted(1),
        bus.publish(topic, RaceEvent(1), EventMetadata(source = SOURCE, scopeId = scopeId)),
      )
      withTimeout(TIMEOUT_MILLIS) { firstHandlerEntered.await() }

      val publisher = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
          bus.publish(topic, RaceEvent(2), EventMetadata(source = SOURCE, scopeId = scopeId))
          publisherOutcome.complete(null)
        } catch (failure: Throwable) {
          publisherOutcome.complete(failure)
          throw failure
        }
      }

      assertTrue(publisher.isActive)
      assertEquals(1, bus.activePublisherCount(scopeId))

      publisher.cancel()
      bus.close()
      publisher.join()

      val outcome = withTimeout(TIMEOUT_MILLIS) { publisherOutcome.await() }
      assertTrue("Caller cancellation must not be translated to CLOSED", outcome is CancellationException)
      assertTrue(publisher.isCancelled)
      assertEquals(0, bus.activePublisherCount(scopeId))
    } finally {
      bus.close()
      handlerGate.complete(Unit)
      collector.cancelAndJoin()
      owner.cancelAndJoin()
    }
  }

  private companion object {
    const val SOURCE = "flow-event-core-test"
    const val TIMEOUT_MILLIS = 5_000L
  }
}
