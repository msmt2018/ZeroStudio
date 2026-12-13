package com.zerostudio.idea.flow.event.core.internal
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Scope sequence state cannot be reclaimed while a collector owns a live partition. */
public class InMemoryEventBusScopeReleaseTest {
  private data object Signal : Event
  @Test public fun releaseScopeRefusesLivePartitionAndReclaimsAfterFinalCollector() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scope-release.lifecycle")
    val scopeId = ScopeId("document:scope-release-lifecycle")
    val collector = launch { bus.events(topic, scopeId).collect { } }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(1, bus.activePartitionCount)
    assertEquals(1, bus.activeUpstreamCount)
    assertFalse(bus.releaseScope(scopeId))
    assertEquals(0, bus.retainedSequenceCount)
    collector.cancelAndJoin()
    withTimeout(TIMEOUT) { while (bus.activePartitionCount != 0) yield() }
    assertEquals(0, bus.activeUpstreamCount)
    assertTrue(bus.releaseScope(scopeId))
    assertTrue(bus.releaseScope(scopeId))
    assertEquals(0, bus.retainedSequenceCount)
    bus.close()
  }
  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }
  private companion object { const val TIMEOUT = 10_000L }
}
