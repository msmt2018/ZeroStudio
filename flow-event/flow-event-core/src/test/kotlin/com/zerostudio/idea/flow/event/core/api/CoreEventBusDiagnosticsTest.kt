package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.delivery.EventDeliveryOptions
import com.zerostudio.idea.flow.event.core.delivery.ReliabilityLevel
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

public class CoreEventBusDiagnosticsTest {
  private data object Signal : Event

  @Test
  public fun snapshotReportsOnlyAggregateLifecycleCounts() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("core-diagnostics.aggregate")
    val scopeId = ScopeId("diagnostics:scope")
    val collector = launch { bus.events(topic, scopeId).collect { } }

    try {
      withTimeout(2_000L) {
        while (bus.subscriberCount(topic, scopeId) == 0) yield()
      }

      val snapshot = bus.snapshot(listOf(scopeId))
      assertEquals(1, snapshot.activeUpstreamCollectors)
      assertEquals(1, snapshot.activePartitions)
      assertEquals(0, snapshot.retainedSequenceCounters)
      assertEquals(0L, snapshot.activePublishers)
      assertEquals(snapshot.activePublishers, snapshot.activeScopePublisherLeases)
    } finally {
      collector.cancelAndJoin()
      bus.close()
    }

    assertEquals(
      CoreEventBusSnapshot(
        activeUpstreamCollectors = 0,
        activePartitions = 0,
        retainedSequenceCounters = 0,
        activePublishers = 0L,
      ),
      bus.snapshot(emptyList()),
    )
  }

  @Test
  public fun inMemoryBusDeclaresOrderedButNeverDurableCapabilities() {
    val bus = InMemoryEventBus(
      EventDeliveryOptions(reliability = ReliabilityLevel.ORDERED),
    )
    try {
      assertEquals(true, bus.capabilities.orderedPerPartition)
      assertFalse(bus.capabilities.durable)
      assertEquals(64, bus.capabilities.maxBufferCapacity)
    } finally {
      bus.close()
    }
  }

  @Test
  public fun snapshotRejectsDuplicateScopeAggregationKeys() {
    val bus = InMemoryEventBus()
    val scopeId = ScopeId("diagnostics:duplicate")
    try {
      assertThrows(IllegalArgumentException::class.java) {
        bus.snapshot(listOf(scopeId, scopeId))
      }
    } finally {
      bus.close()
    }
  }

  @Test
  public fun snapshotRejectsScopeAggregationBeyondTheHardBound() {
    val bus = InMemoryEventBus()
    try {
      val scopeIds = List(CoreEventBusDiagnostics.MAX_SCOPE_IDS + 1) { index ->
        ScopeId("diagnostics:scope-$index")
      }
      assertThrows(IllegalArgumentException::class.java) {
        bus.snapshot(scopeIds)
      }
      assertTrue(scopeIds.isNotEmpty())
    } finally {
      bus.close()
    }
  }
}
