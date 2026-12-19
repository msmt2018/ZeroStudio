package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bus shutdown must clear both owner indexes after closing active partitions. */
public class InMemoryEventBusIndexCloseTest {
  private data class Signal(val value: Int) : Event

  @Test
  public fun closeClearsPartitionAndSequenceIndexesForEveryScope() = runBlocking {
    val bus = InMemoryEventBus()
    val topics = listOf(
      EventTopic.of<Signal>("index-close.first"),
      EventTopic.of<Signal>("index-close.second"),
    )
    val scopes = listOf(ScopeId("project:index-close-a"), ScopeId("project:index-close-b"))
    val collectors = scopes.flatMap { scopeId ->
      topics.map { topic -> launch { bus.events(topic, scopeId).collect { } } }
    }

    try {
      awaitCondition { bus.activePartitionCount == scopes.size * topics.size }
      awaitCondition {
        scopes.indices.all { scopeIndex ->
          topics.indices.all { topicIndex ->
            bus.subscriberCount(topics[topicIndex], scopes[scopeIndex]) == 1
          }
        }
      }
      scopes.forEachIndexed { scopeIndex, scopeId ->
        topics.forEachIndexed { topicIndex, topic ->
          assertEquals(
            DeliveryResult.Accepted(1),
            bus.publish(
              topic,
              Signal(scopeIndex * 10 + topicIndex),
              EventMetadata(source = SOURCE, scopeId = scopeId),
            ),
          )
        }
      }
      assertEquals(scopes.size * topics.size, bus.retainedSequenceCount)

      bus.close()
      collectors.forEach { withTimeout(TIMEOUT_MILLIS) { it.join() } }

      assertEquals(0, bus.activePartitionCount)
      assertEquals(0, bus.retainedSequenceCount)
      scopes.forEach { scopeId ->
        assertEquals(0, bus.activePartitionCount(scopeId))
        assertEquals(0, bus.retainedSequenceCount(scopeId))
        assertEquals(0, bus.activePublisherCount(scopeId))
        assertTrue(bus.releaseScope(scopeId))
      }
      assertEquals(0, bus.activeUpstreamCount)
    } finally {
      collectors.forEach { it.cancelAndJoin() }
      bus.close()
    }
  }

  private suspend fun awaitCondition(condition: () -> Boolean) {
    withTimeout(TIMEOUT_MILLIS) {
      while (!condition()) yield()
    }
  }

  private companion object {
    const val SOURCE = "index-close-test"
    const val TIMEOUT_MILLIS = 15_000L
  }
}
