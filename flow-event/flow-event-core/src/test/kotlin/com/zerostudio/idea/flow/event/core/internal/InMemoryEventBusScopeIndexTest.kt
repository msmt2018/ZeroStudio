package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifies the O(1) owner-scope partition index across topics and matching modes. */
public class InMemoryEventBusScopeIndexTest {
  private data object Signal : Event

  @Test
  public fun partitionCountsTrackTopicAndMatchingModeIndependently() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scope-index.partition-count")
    val ownerId = ScopeId("workspace:scope-index-owner")
    val otherId = ScopeId("workspace:scope-index-other")
    val owner = EventScope(ownerId, EventScopeType.WORKSPACE)
    val other = EventScope(otherId, EventScopeType.WORKSPACE)

    val exact = launch { bus.eventsScoped(topic, owner, EventScopeMatcher.Mode.EXACT).collect { } }
    val descendants = launch {
      bus.eventsScoped(topic, owner, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).collect { }
    }
    val otherScope = launch {
      bus.eventsScoped(topic, other, EventScopeMatcher.Mode.EXACT).collect { }
    }

    try {
      awaitCondition { bus.activePartitionCount == 3 }
      assertEquals(2, bus.activePartitionCount(ownerId))
      assertEquals(1, bus.activePartitionCount(otherId))

      exact.cancelAndJoin()
      awaitCondition { bus.activePartitionCount(ownerId) == 1 }
      assertEquals(1, bus.activePartitionCount(otherId))

      descendants.cancelAndJoin()
      awaitCondition { bus.activePartitionCount(ownerId) == 0 }
      assertEquals(1, bus.activePartitionCount(otherId))
      assertEquals(0, bus.activePartitionCount)

      otherScope.cancelAndJoin()
      awaitCondition { bus.activePartitionCount == 0 }
      assertEquals(0, bus.activePartitionCount(otherId))
      assertTrueRelease(bus, ownerId)
      assertTrueRelease(bus, otherId)
    } finally {
      exact.cancelAndJoin()
      descendants.cancelAndJoin()
      otherScope.cancelAndJoin()
      bus.close()
    }
  }

  private suspend fun awaitCondition(condition: () -> Boolean) {
    withTimeout(TIMEOUT_MILLIS) {
      while (!condition()) yield()
    }
  }

  private fun assertTrueRelease(bus: InMemoryEventBus, scopeId: ScopeId) {
    check(bus.releaseScope(scopeId)) { "Scope $scopeId should be reclaimable after partition teardown" }
  }

  private companion object {
    const val TIMEOUT_MILLIS = 10_000L
  }
}
