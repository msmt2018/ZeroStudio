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

/** Verifies bounded scope-local sequence-index cleanup over a large independent topology. */
public class InMemoryEventBusSequenceIndexStressTest {
  private data class Signal(val value: Int) : Event

  @Test
  public fun independentOwnersRetainAndReleaseOnlyTheirOwnPartitionSequences() = runBlocking {
    val bus = InMemoryEventBus()
    val topics = List(TOPIC_COUNT) { index ->
      EventTopic.of<Signal>("sequence-index-stress.topic-$index")
    }
    val scopes = List(SCOPE_COUNT) { index -> ScopeId("project:sequence-index-stress-$index") }
    val receivers = scopes.flatMap { scopeId ->
      topics.mapIndexed { index, topic ->
        async { bus.events(topic, scopeId).first() to (scopeId to index) }
      }
    }

    topics.forEach { topic ->
      scopes.forEach { scopeId ->
        awaitCondition { bus.subscriberCount(topic, scopeId) == 1 }
      }
    }

    scopes.forEach { scopeId ->
      topics.forEachIndexed { index, topic ->
        assertEquals(
          DeliveryResult.Accepted(1),
          bus.publish(
            topic,
            Signal(index),
            EventMetadata(source = SOURCE, scopeId = scopeId),
          ),
        )
      }
    }

    val received = receivers.awaitAll()
    assertEquals(SCOPE_COUNT * TOPIC_COUNT, received.size)
    received.forEach { (envelope, ownerAndTopic) ->
      assertEquals(ownerAndTopic.second, envelope.payload.value)
      assertEquals(ownerAndTopic.first, envelope.metadata.scopeId)
    }
    awaitCondition { bus.activePartitionCount == 0 }
    assertEquals(SCOPE_COUNT * TOPIC_COUNT, bus.retainedSequenceCount)

    scopes.asReversed().forEachIndexed { index, scopeId ->
      assertEquals(TOPIC_COUNT, bus.retainedSequenceCount(scopeId))
      assertTrue(bus.releaseScope(scopeId))
      assertEquals(0, bus.retainedSequenceCount(scopeId))
      val remainingOwners = scopes.size - index - 1
      assertEquals(remainingOwners * TOPIC_COUNT, bus.retainedSequenceCount)
    }
    assertEquals(0, bus.retainedSequenceCount)
    bus.close()
  }

  private suspend fun awaitCondition(condition: () -> Boolean) {
    withTimeout(TIMEOUT_MILLIS) {
      while (!condition()) yield()
    }
  }

  private companion object {
    const val SOURCE = "sequence-index-stress-test"
    const val SCOPE_COUNT = 24
    const val TOPIC_COUNT = 4
    const val TIMEOUT_MILLIS = 20_000L
  }
}
