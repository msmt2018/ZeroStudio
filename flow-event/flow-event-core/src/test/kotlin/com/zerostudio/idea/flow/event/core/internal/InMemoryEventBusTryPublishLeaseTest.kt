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

/** Accepted tryPublish completes synchronously and must leave no in-flight publisher lease. */
public class InMemoryEventBusTryPublishLeaseTest {
  private data class Signal(val value: Int) : Event
  @Test public fun acceptedTryPublishDoesNotRetainPublisherLease() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("publisher-lease.try-publish")
    val scopeId = ScopeId("document:publisher-lease-try")
    val received = async { bus.events(topic, scopeId).first() }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(DeliveryResult.Accepted(1), bus.tryPublish(topic, Signal(73),
      EventMetadata(source = "try-publish-lease-test", scopeId = scopeId)))
    assertEquals(73, received.await().payload.value)
    assertEquals(0, bus.activePublisherCount(scopeId))
    assertEquals(0, bus.activePartitionCount)
    assertEquals(0, bus.activeUpstreamCount)
    assertEquals(1, bus.retainedSequenceCount)
    assertTrue(bus.releaseScope(scopeId))
    assertEquals(0, bus.retainedSequenceCount)
    bus.close()
  }
  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }
  private companion object { const val TIMEOUT = 10_000L }
}
