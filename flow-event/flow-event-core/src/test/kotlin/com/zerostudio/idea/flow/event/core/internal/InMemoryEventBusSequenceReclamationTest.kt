package com.zerostudio.idea.flow.event.core.internal
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Explicit scope-owner release defines the sequence continuity boundary after idle eviction. */
public class InMemoryEventBusSequenceReclamationTest {
  private data class Signal(val ordinal: Int) : Event
  @Test public fun explicitReleaseStartsFreshSequenceForNextOwnerLifetime() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("sequence-reclamation.owner-boundary")
    val scopeId = ScopeId("document:sequence-reclamation")
    val metadata = EventMetadata(source = "sequence-reclamation-test", scopeId = scopeId)
    val first = async { bus.events(topic, scopeId).first() }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata))
    assertEquals(0L, first.await().metadata.sequence?.value)
    awaitNoPartitions(bus)
    assertEquals(1, bus.retainedSequenceCount)
    assertTrue(bus.releaseScope(scopeId))
    assertEquals(0, bus.retainedSequenceCount)
    val second = async { bus.events(topic, scopeId).first() }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(2), metadata))
    assertEquals(0L, second.await().metadata.sequence?.value)
    awaitNoPartitions(bus)
    assertTrue(bus.releaseScope(scopeId))
    assertEquals(0, bus.retainedSequenceCount)
    bus.close()
  }
  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }
  private suspend fun awaitNoPartitions(bus: InMemoryEventBus) {
    withTimeout(TIMEOUT) { while (bus.activePartitionCount != 0) yield() }
  }
  private companion object { const val TIMEOUT = 10_000L }
}
