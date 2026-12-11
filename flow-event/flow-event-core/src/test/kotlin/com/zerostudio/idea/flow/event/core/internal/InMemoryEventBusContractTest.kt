package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryEventBusContractTest {
  private data class Signal(val sequence: Int) : Event

  @Test
  fun collectorsReceiveBroadcastWithinSameScope() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.signal")
    val scope = ScopeId("workspace:test")
    val first = async { bus.events(topic, scope).first() }
    val second = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope, expected = 2)

    val result = bus.publish(topic, Signal(42), metadata(scope))
    assertEquals(DeliveryResult.Accepted(2), result)
    assertEquals(42, first.await().payload.sequence)
    assertEquals(42, second.await().payload.sequence)
    bus.close()
  }

  @Test
  fun differentScopesDoNotReceiveEachOthersEvents() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.scoped")
    val alpha = ScopeId("project:alpha")
    val beta = ScopeId("project:beta")
    val alphaReceived = async { bus.events(topic, alpha).first() }
    val betaReceived = async { bus.events(topic, beta).first() }
    awaitSubscribers(bus, topic, alpha)
    awaitSubscribers(bus, topic, beta)

    bus.publish(topic, Signal(1), metadata(alpha))
    bus.publish(topic, Signal(2), metadata(beta))

    assertEquals(1, alphaReceived.await().payload.sequence)
    assertEquals(2, betaReceived.await().payload.sequence)
    bus.close()
  }

  @Test
  fun tryPublishRejectsWhenRendezvousCannotAcceptImmediately() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy.Rendezvous)
    val topic = EventTopic.of<Signal>("contract.rendezvous")
    val scope = ScopeId("scope:rendezvous")
    val collector = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope)

    val result = bus.tryPublish(topic, Signal(9), metadata(scope))
    assertEquals(DeliveryResult.Rejected(RejectionReason.BUFFER_FULL), result)

    bus.publish(topic, Signal(10), metadata(scope))
    assertEquals(10, collector.await().payload.sequence)
    bus.close()
  }

  @Test
  fun publishAfterCloseIsRejected() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.closed")
    val scope = ScopeId("scope:closed")
    bus.close()

    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.publish(topic, Signal(1), metadata(scope)),
    )
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublish(topic, Signal(2), metadata(scope)),
    )
  }

  @Test
  fun collectorCancellationRemovesSubscription() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.cancel")
    val scope = ScopeId("scope:cancel")
    val collector = async { bus.events(topic, scope).collect { yield() } }
    awaitSubscribers(bus, topic, scope)

    collector.cancelAndJoin()
    assertEquals(0, bus.subscriberCount(topic, scope))
    bus.close()
  }

  private suspend fun awaitSubscribers(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scope: ScopeId,
    expected: Int = 1,
  ) {
    while (bus.subscriberCount(topic, scope) < expected) yield()
  }

  private fun metadata(scope: ScopeId) = EventMetadata(source = "contract-test", scopeId = scope)
}
