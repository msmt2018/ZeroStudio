package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies publisher ownership independently from collector and partition lifetimes. */
public class InMemoryEventBusPublisherLeaseTest {
  private data class Signal(val id: Long) : Event

  @Test
  public fun suspendingPublisherLeaseCoversBackpressureAndIsReleasedAfterAdmission() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("publisher-lease.suspend")
    val scope = ScopeId("document:publisher-lease-suspend")
    val handlerEntered = CompletableDeferred<Unit>()
    val releaseHandler = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect { envelope ->
        if (envelope.payload.id == 1L) {
          handlerEntered.complete(Unit)
          releaseHandler.await()
        }
      }
    }
    awaitSubscribers(bus, topic, scope)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata(scope)))
    handlerEntered.await()
    val blockedEventId = fillUntilFull(bus, topic, scope, 2L)
    val result = CompletableDeferred<DeliveryResult>()
    val publisher = launch(start = CoroutineStart.UNDISPATCHED) {
      result.complete(bus.publish(topic, Signal(blockedEventId), metadata(scope)))
    }

    assertTrue(publisher.isActive)
    assertEquals(1, bus.activePublisherCount(scope))
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS),
      bus.tryPublish(topic, Signal(blockedEventId + 1), metadata(scope)),
    )
    assertEquals(1, bus.activePublisherCount(scope))

    releaseHandler.complete(Unit)
    assertEquals(DeliveryResult.Accepted(1), withTimeout(TIMEOUT_MILLIS) { result.await() })
    publisher.join()
    assertEquals(0, bus.activePublisherCount(scope))
    collector.cancelAndJoin()
    awaitNoUpstreams(bus)
    assertTrue(bus.releaseScope(scope))
    bus.close()
  }

  @Test
  public fun callerCancellationReleasesEveryWaitingPublisherLease() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("publisher-lease.cancel")
    val scope = ScopeId("document:publisher-lease-cancel")
    val handlerEntered = CompletableDeferred<Unit>()
    val releaseHandler = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect { envelope ->
        if (envelope.payload.id == 1L) {
          handlerEntered.complete(Unit)
          releaseHandler.await()
        }
      }
    }
    awaitSubscribers(bus, topic, scope)
    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata(scope)))
    handlerEntered.await()
    val firstBlockedId = fillUntilFull(bus, topic, scope, 2L)

    val publishers = (0 until 8).map { index ->
      launch(start = CoroutineStart.UNDISPATCHED) {
        bus.publish(topic, Signal(firstBlockedId + index), metadata(scope))
      }
    }
    assertTrue(publishers.all { it.isActive })
    assertEquals(8, bus.activePublisherCount(scope))
    publishers.forEach { it.cancelAndJoin() }
    assertEquals(0, bus.activePublisherCount(scope))

    releaseHandler.complete(Unit)
    collector.cancelAndJoin()
    awaitNoUpstreams(bus)
    assertTrue(bus.releaseScope(scope))
    bus.close()
  }

  @Test
  public fun publisherLeasesAreIsolatedBySubscriptionScope() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("publisher-lease.scope-isolation")
    val completedScope = ScopeId("document:publisher-lease-completed")
    val activeScope = ScopeId("document:publisher-lease-active")
    val activeHandlerEntered = CompletableDeferred<Unit>()
    val releaseActiveHandler = CompletableDeferred<Unit>()
    val completedCollector = async { bus.events(topic, completedScope).first() }
    val activeCollector = launch {
      bus.events(topic, activeScope).collect { envelope ->
        if (envelope.payload.id == 10L) {
          activeHandlerEntered.complete(Unit)
          releaseActiveHandler.await()
        }
      }
    }
    awaitSubscribers(bus, topic, completedScope)
    awaitSubscribers(bus, topic, activeScope)

    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(1), metadata(completedScope)))
    assertEquals(1L, completedCollector.await().payload.id)
    awaitNoSubscribers(bus, topic, completedScope)
    assertTrue(bus.releaseScope(completedScope))

    assertEquals(DeliveryResult.Accepted(1), bus.publish(topic, Signal(10), metadata(activeScope)))
    activeHandlerEntered.await()
    val blockedEventId = fillUntilFull(bus, topic, activeScope, 11L)
    val blockedResult = CompletableDeferred<DeliveryResult>()
    val blockedPublisher = launch(start = CoroutineStart.UNDISPATCHED) {
      blockedResult.complete(bus.publish(topic, Signal(blockedEventId), metadata(activeScope)))
    }
    assertTrue(blockedPublisher.isActive)
    assertEquals(1, bus.activePublisherCount(activeScope))
    assertEquals(0, bus.activePublisherCount(completedScope))
    assertTrue(bus.releaseScope(completedScope))

    releaseActiveHandler.complete(Unit)
    assertEquals(DeliveryResult.Accepted(1), withTimeout(TIMEOUT_MILLIS) { blockedResult.await() })
    blockedPublisher.join()
    assertEquals(0, bus.activePublisherCount(activeScope))
    activeCollector.cancelAndJoin()
    awaitNoUpstreams(bus)
    assertTrue(bus.releaseScope(activeScope))
    bus.close()
  }

  private suspend fun fillUntilFull(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scope: ScopeId,
    firstId: Long,
  ): Long = withTimeout(TIMEOUT_MILLIS) {
    var nextId = firstId
    while (true) {
      when (val result = bus.tryPublish(topic, Signal(nextId), metadata(scope))) {
        is DeliveryResult.Accepted -> nextId++
        DeliveryResult.Rejected(RejectionReason.BUFFER_FULL) -> return@withTimeout nextId
        else -> error("Expected bounded admission or BUFFER_FULL, received $result")
      }
      check(nextId - firstId <= MAX_BUFFERED_EVENTS)
    }
    error("Unreachable")
  }

  private suspend fun awaitSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT_MILLIS) { while (bus.subscriberCount(topic, scope) != 1) yield() }
  }

  private suspend fun awaitNoSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scope: ScopeId) {
    withTimeout(TIMEOUT_MILLIS) { while (bus.subscriberCount(topic, scope) != 0) yield() }
  }

  private suspend fun awaitNoUpstreams(bus: InMemoryEventBus) {
    withTimeout(TIMEOUT_MILLIS) { while (bus.activeUpstreamCount != 0) yield() }
  }

  private fun metadata(scope: ScopeId) = EventMetadata(source = "publisher-lease-test", scopeId = scope)

  private companion object {
    const val TIMEOUT_MILLIS = 15_000L
    const val MAX_BUFFERED_EVENTS = 8L
  }
}
