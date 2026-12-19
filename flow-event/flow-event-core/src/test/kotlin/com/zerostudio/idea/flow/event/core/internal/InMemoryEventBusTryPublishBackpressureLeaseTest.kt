package com.zerostudio.idea.flow.event.core.internal
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** BUFFER_FULL is an explicit outcome and must release the synchronous publisher lease. */
public class InMemoryEventBusTryPublishBackpressureLeaseTest {
  private data class Signal(val id: Int) : Event
  @Test public fun bufferFullTryPublishRejectsAndReleasesLeaseImmediately() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("publisher-lease.try-buffer-full")
    val scopeId = ScopeId("document:publisher-lease-try-buffer-full")
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val collector = launch { bus.events(topic, scopeId).collect {
      if (it.payload.id == 1) { entered.complete(Unit); release.await() }
    } }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata(scopeId)))
    entered.await()
    var nextId = 2
    while (true) {
      val admission = bus.tryPublish(topic, Signal(nextId), metadata(scopeId))
      if (admission == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
      assertEquals(DeliveryResult.Accepted(1), admission)
      assertEquals(0, bus.activePublisherCount(scopeId))
      nextId++
      assertTrue("Unexpectedly large in-flight buffer", nextId <= 8)
    }
    assertEquals(0, bus.activePublisherCount(scopeId))
    assertTrue(bus.snapshot(listOf(scopeId)).backpressureRejections > 0L)
    release.complete(Unit)
    collector.cancelAndJoin()
    withTimeout(TIMEOUT) { while (bus.activeUpstreamCount != 0) yield() }
    assertEquals(0, bus.activePartitionCount)
    check(bus.releaseScope(scopeId)) { "Scope release must succeed after publisher and collector teardown" }
    bus.close()
  }
  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }
  private fun metadata(scope: ScopeId) = EventMetadata(source = "try-buffer-full-lease-test", scopeId = scope)
  private companion object { const val TIMEOUT = 10_000L }
}
