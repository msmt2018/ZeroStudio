package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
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

/** Exercises scope-index creation and reclamation under a many-owner partition topology. */
public class InMemoryEventBusScopeIndexStressTest {
  private data object Signal : Event

  @Test
  public fun manyScopesReleaseTheirPartitionCountsWithoutCrossOwnerLeakage() = runBlocking {
    val bus = InMemoryEventBus()
    val topics = listOf(
      EventTopic.of<Signal>("scope-index-stress.first"),
      EventTopic.of<Signal>("scope-index-stress.second"),
    )
    val scopes = List(SCOPE_COUNT) { index -> ScopeId("workspace:scope-index-stress-$index") }
    val collectorsByScope = scopes.map { scopeId ->
      topics.map { topic -> launch { bus.events(topic, scopeId).collect { } } }
    }

    try {
      awaitCondition { bus.activePartitionCount == SCOPE_COUNT * topics.size }
      scopes.forEach { scopeId -> assertEquals(2, bus.activePartitionCount(scopeId)) }

      collectorsByScope.forEachIndexed { index, collectors ->
        if (index % 2 == 0) collectors.forEach { it.cancelAndJoin() }
      }
      awaitCondition {
        scopes.filterIndexed { index, _ -> index % 2 == 0 }
          .all { bus.activePartitionCount(it) == 0 }
      }
      scopes.filterIndexed { index, _ -> index % 2 == 1 }.forEach {
        assertEquals(2, bus.activePartitionCount(it))
      }

      collectorsByScope.forEachIndexed { index, collectors ->
        if (index % 2 == 1) collectors.forEach { it.cancelAndJoin() }
      }
      awaitCondition { bus.activePartitionCount == 0 }

      scopes.forEach { scopeId ->
        assertEquals(0, bus.activePartitionCount(scopeId))
        assertTrue(bus.releaseScope(scopeId))
      }
      assertEquals(0, bus.retainedSequenceCount)
    } finally {
      collectorsByScope.flatten().forEach { it.cancelAndJoin() }
      bus.close()
    }
  }

  private suspend fun awaitCondition(condition: () -> Boolean) {
    withTimeout(TIMEOUT_MILLIS) {
      while (!condition()) yield()
    }
  }

  private companion object {
    const val SCOPE_COUNT = 48
    const val TIMEOUT_MILLIS = 15_000L
  }
}
