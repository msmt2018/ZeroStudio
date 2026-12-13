package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scope-local sequence indexing must not scan or reclaim unrelated owners' retained keys. */
public class InMemoryEventBusSequenceIndexTest {
  private data class Signal(val value: Int) : Event

  @Test
  public fun releasingOneScopeRemovesOnlyItsTopicSequenceKeys() = runBlocking {
    val bus = InMemoryEventBus()
    val topics = List(3) { index -> EventTopic.of<Signal>("sequence-index.topic-$index") }
    val owner = ScopeId("project:sequence-index-owner")
    val other = ScopeId("project:sequence-index-other")
    val ownerMetadata = EventMetadata(source = SOURCE, scopeId = owner)
    val otherMetadata = EventMetadata(source = SOURCE, scopeId = other)

    val ownerReceivers = topics.map { topic -> async { bus.events(topic, owner).first() } }
    topics.forEach { topic -> awaitCondition { bus.subscriberCount(topic, owner) == 1 } }
    topics.forEachIndexed { index, topic ->
      assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(index), ownerMetadata))
    }
    ownerReceivers.awaitAll()
    awaitCondition { bus.activePartitionCount(owner) == 0 }

    val otherReceiver = async { bus.events(topics.first(), other).first() }
    awaitCondition { bus.subscriberCount(topics.first(), other) == 1 }
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topics.first(), Signal(99), otherMetadata))
    assertEquals(99, otherReceiver.await().payload.value)
    awaitCondition { bus.activePartitionCount(other) == 0 }

    assertEquals(3, bus.retainedSequenceCount(owner))
    assertEquals(1, bus.retainedSequenceCount(other))
    assertEquals(4, bus.retainedSequenceCount)

    assertTrue(bus.releaseScope(owner))
    assertEquals(0, bus.retainedSequenceCount(owner))
    assertEquals(1, bus.retainedSequenceCount(other))
    assertEquals(1, bus.retainedSequenceCount)

    assertTrue(bus.releaseScope(other))
    assertTrue(bus.releaseScope(other))
    assertEquals(0, bus.retainedSequenceCount)
    bus.close()
  }

  private suspend fun awaitCondition(condition: () -> Boolean) {
    withTimeout(TIMEOUT_MILLIS) {
      while (!condition()) yield()
    }
  }

  private companion object {
    const val SOURCE = "sequence-index-test"
    const val TIMEOUT_MILLIS = 10_000L
  }
}
