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

/** Shutdown must unwind an in-flight publisher lease and report bus closure distinctly. */
public class InMemoryEventBusCloseLeaseTest {
  private data class Signal(val id: Long) : Event
  @Test public fun closeRejectsSuspendedPublisherAndReleasesItsLease() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("publisher-lease.close")
    val scopeId = ScopeId("document:publisher-lease-close")
    val entered = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
    val collector = launch { bus.events(topic, scopeId).collect {
      if (it.payload.id == 1L) { entered.complete(Unit); release.await() }
    } }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata(scopeId)))
    entered.await()
    var nextId = 2L
    while (true) {
      val admission = bus.tryPublish(topic, Signal(nextId), metadata(scopeId))
      if (admission == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
      assertTrue("Expected bounded admission, got $admission", admission is DeliveryResult.Accepted)
      nextId++
      assertTrue("Unexpectedly large in-flight buffer", nextId <= 8L)
    }
    val result = CompletableDeferred<DeliveryResult>()
    val publisher = launch(start = CoroutineStart.UNDISPATCHED) {
      result.complete(bus.publish(topic, Signal(nextId), metadata(scopeId)))
    }
    assertTrue(publisher.isActive)
    assertEquals(1, bus.activePublisherCount(scopeId))
    bus.close()
    assertEquals(DeliveryResult.Rejected(RejectionReason.CLOSED), withTimeout(TIMEOUT) { result.await() })
    publisher.join()
    assertEquals(0, bus.activePublisherCount(scopeId))
    release.complete(Unit)
    withTimeout(TIMEOUT) { collector.join() }
    assertEquals(0, bus.activeUpstreamCount)
    assertEquals(0, bus.activePartitionCount)
  }
  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }
  private fun metadata(scope: ScopeId) = EventMetadata(source = "close-lease-test", scopeId = scope)
  private companion object { const val TIMEOUT = 10_000L }
}
