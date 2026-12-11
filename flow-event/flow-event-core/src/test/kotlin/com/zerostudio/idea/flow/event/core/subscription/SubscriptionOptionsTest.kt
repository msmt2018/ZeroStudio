package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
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

class SubscriptionOptionsTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun filtersPerSubscriberAndContinuesAfterReportedHandlerFailure() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.options.continue")
    val scopeId = ScopeId("workspace:subscription-options")
    val ownerJob = SupervisorJob(coroutineContext[Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val received = CompletableDeferred<Int>()
    val failures = CompletableDeferred<Pair<Int, String>>()

    val handle = bus.subscribeIn(
      topic = topic,
      scopeId = scopeId,
      ownerScope = ownerScope,
      options = SubscriptionOptions(
        filter = { it.payload.value >= 2 },
        failurePolicy = SubscriptionFailurePolicy.CONTINUE,
        onFailure = { envelope, failure ->
          failures.complete(envelope.payload.value to failure.message.orEmpty())
        },
      ),
    ) { envelope ->
      if (envelope.payload.value == 2) error("handler failed")
      received.complete(envelope.payload.value)
    }

    awaitSubscriber(bus, topic, scopeId)
    assertTrue(bus.publish(topic, Signal(1), metadata(scopeId)) is DeliveryResult.Accepted)
    assertTrue(bus.publish(topic, Signal(2), metadata(scopeId)) is DeliveryResult.Accepted)
    assertEquals(2 to "handler failed", withTimeout(2_000) { failures.await() })
    assertTrue(bus.publish(topic, Signal(3), metadata(scopeId)) is DeliveryResult.Accepted)
    assertEquals(3, withTimeout(2_000) { received.await() })
    assertTrue(handle.isActive)

    handle.cancelAndJoin()
    ownerJob.cancelAndJoin()
    bus.close()
  }

  @Test
  fun cancellationIsNeverReportedAsOrdinarySubscriberFailure() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.options.cancellation")
    val scopeId = ScopeId("workspace:subscription-cancellation")
    val ownerJob = SupervisorJob(coroutineContext[Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val failureReported = CompletableDeferred<Unit>()
    val handle = bus.subscribeIn(
      topic = topic,
      scopeId = scopeId,
      ownerScope = ownerScope,
      options = SubscriptionOptions(
        failurePolicy = SubscriptionFailurePolicy.CONTINUE,
        onFailure = { _, _ -> failureReported.complete(Unit) },
      ),
    ) {
      throw kotlinx.coroutines.CancellationException("stop subscription")
    }

    awaitSubscriber(bus, topic, scopeId)
    bus.publish(topic, Signal(1), metadata(scopeId))
    withTimeout(2_000) { handle.join() }

    assertTrue(handle.isCompleted)
    assertTrue(!failureReported.isCompleted)
    ownerJob.cancelAndJoin()
    bus.close()
  }

  private suspend fun awaitSubscriber(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scopeId: ScopeId,
  ) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) == 0) yield()
    }
  }

  private fun metadata(scopeId: ScopeId) =
    EventMetadata(source = "subscription-options-test", scopeId = scopeId)
}
