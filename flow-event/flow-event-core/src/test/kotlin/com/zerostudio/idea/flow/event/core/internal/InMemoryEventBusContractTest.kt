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
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryEventBusContractTest {
  private data class Signal(val sequence: Int) : Event

  @Test
  fun collectorsReceiveBroadcastWithinSameScope() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.signal")
    val scope = ScopeId("workspace:test")
    val first = async { bus.events(topic, scope).first() }
    val second = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope, expected = 2)

    val result = bus.publish(topic, Signal(42), metadata(scope))
    assertEquals(DeliveryResult.Accepted(2), result)
    assertEquals(42, first.await().payload.sequence)
    assertEquals(42, second.await().payload.sequence)
    bus.close()
  }

  @Test
  fun differentScopesDoNotReceiveEachOthersEvents() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.scoped")
    val alpha = ScopeId("project:alpha")
    val beta = ScopeId("project:beta")
    val alphaReceived = async { bus.events(topic, alpha).first() }
    val betaReceived = async { bus.events(topic, beta).first() }
    awaitSubscribers(bus, topic, alpha)
    awaitSubscribers(bus, topic, beta)

    bus.publish(topic, Signal(1), metadata(alpha))
    bus.publish(topic, Signal(2), metadata(beta))

    assertEquals(1, alphaReceived.await().payload.sequence)
    assertEquals(2, betaReceived.await().payload.sequence)
    bus.close()
  }

  @Test
  fun tryPublishRejectsWhenRendezvousCannotAcceptImmediately() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy.Rendezvous)
    val topic = EventTopic.of<Signal>("contract.rendezvous")
    val scope = ScopeId("scope:rendezvous")
    val collector = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope)

    val result = bus.tryPublish(topic, Signal(9), metadata(scope))
    assertEquals(DeliveryResult.Rejected(RejectionReason.BUFFER_FULL), result)

    bus.publish(topic, Signal(10), metadata(scope))
    assertEquals(10, collector.await().payload.sequence)
    bus.close()
  }

  @Test
  fun publishAfterCloseIsRejected() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.closed")
    val scope = ScopeId("scope:closed")
    bus.close()

    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.publish(topic, Signal(1), metadata(scope)),
    )
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublish(topic, Signal(2), metadata(scope)),
    )
  }

  @Test
  fun collectorCancellationRemovesSubscription() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.cancel")
    val scope = ScopeId("scope:cancel")
    val collector = async { bus.events(topic, scope).collect { yield() } }
    awaitSubscribers(bus, topic, scope)
    assertEquals(1, bus.activeUpstreamCount)

    collector.cancelAndJoin()
    assertEquals(0, bus.subscriberCount(topic, scope))
    assertEquals(0, bus.activeUpstreamCount)
    assertEquals(0, bus.activePartitionCount)
    assertTrue(bus.releaseScope(scope))
    bus.close()
  }

  @Test
  fun sequenceSurvivesIdlePartitionEvictionUntilScopeRelease() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.sequence-after-eviction")
    val scope = ScopeId("document:sequence-after-eviction")

    val first = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope)
    bus.publish(topic, Signal(1), metadata(scope))
    assertEquals(0L, first.await().metadata.sequence?.value)
    assertEquals(0, bus.activePartitionCount)
    assertEquals(1, bus.retainedSequenceCount)

    val second = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope)
    bus.publish(topic, Signal(2), metadata(scope))
    assertEquals(1L, second.await().metadata.sequence?.value)
    assertEquals(0, bus.activePartitionCount)

    assertTrue(bus.releaseScope(scope))
    assertEquals(0, bus.retainedSequenceCount)
    val restarted = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope)
    bus.publish(topic, Signal(3), metadata(scope))
    assertEquals(0L, restarted.await().metadata.sequence?.value)
    bus.close()
  }

  @Test
  fun scopeCannotBeReleasedWhileSubscriptionIsActive() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.scope-release")
    val scope = ScopeId("document:active-release")
    val collector = launch { bus.events(topic, scope).collect { yield() } }
    awaitSubscribers(bus, topic, scope)

    assertTrue(!bus.releaseScope(scope))
    collector.cancelAndJoin()
    assertTrue(bus.releaseScope(scope))
    assertEquals(0, bus.activePartitionCount)
    bus.close()
  }

  @Test
  fun closeCompletesActiveCollectorsAndRejectsFutureOperations() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.close.collector")
    val scope = ScopeId("scope:close.collector")
    val collector = async { bus.events(topic, scope).toList() }
    awaitSubscribers(bus, topic, scope)

    bus.close()

    assertTrue(collector.await().isEmpty())
    assertEquals(0, bus.subscriberCount(topic, scope))
    assertEquals(0, bus.activeUpstreamCount)
    assertEquals(0, bus.activePartitionCount)
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublish(topic, Signal(1), metadata(scope)),
    )
    try {
      bus.events(topic, scope)
      throw AssertionError("Expected closed bus to reject new subscriptions")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("closed"))
    }
  }

  @Test
  fun previouslyObtainedFlowCollectedAfterCloseCompletesNormally() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("contract.flow-after-close")
    val scope = ScopeId("workspace:flow-after-close")
    val events = bus.events(topic, scope)

    bus.close()

    assertTrue(withTimeout(2_000) { events.toList() }.isEmpty())
    assertEquals(0, bus.activePartitionCount)
  }

  @Test
  fun closeReleasesPublisherSuspendedBySlowCollector() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy.Bounded.copy(capacity = 1))
    val topic = EventTopic.of<Signal>("contract.close.backpressure")
    val scope = ScopeId("scope:close.backpressure")
    val handlerEntered = CompletableDeferred<Unit>()
    val releaseHandler = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect {
        handlerEntered.complete(Unit)
        releaseHandler.await()
      }
    }
    awaitSubscribers(bus, topic, scope)
    bus.publish(topic, Signal(1), metadata(scope))
    handlerEntered.await()

    var value = 2
    var acceptedCount = 0
    while (true) {
      val result = bus.tryPublish(topic, Signal(value++), metadata(scope))
      if (result == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
      assertTrue("Expected bounded partition admission, got $result", result is DeliveryResult.Accepted)
      assertTrue("Unexpectedly large in-flight buffer", ++acceptedCount <= 4)
    }

    val blockedResult = CompletableDeferred<DeliveryResult>()
    // UNDISPATCHED enters publish synchronously and returns only when the bounded emitter
    // suspends. This avoids inferring publisher ownership from a racing tryPublish poll.
    val blockedPublisher = launch(start = CoroutineStart.UNDISPATCHED) {
      blockedResult.complete(bus.publish(topic, Signal(value), metadata(scope)))
    }
    assertTrue("The publisher must be suspended by the full partition buffer", blockedPublisher.isActive)
    assertEquals(1, bus.activePublisherCount(scope))

    bus.close()
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      withTimeout(2_000) { blockedResult.await() },
    )
    assertEquals(0, bus.activePublisherCount(scope))
    withTimeout(2_000) {
      while (bus.activeUpstreamCount != 0) yield()
    }
    assertTrue("Bus close must not cancel the caller-owned handler", collector.isActive)

    releaseHandler.complete(Unit)
    withTimeout(2_000) { collector.join() }
    assertTrue("The caller-owned collection must complete normally", !collector.isCancelled)
    assertEquals(0, bus.activePartitionCount)
  }

  @Test
  fun closeReleasesUpstreamWithoutCancellingCallerOwnedHandler() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy.Bounded.copy(capacity = 1))
    val topic = EventTopic.of<Signal>("contract.buffer.full")
    val scope = ScopeId("scope:buffer.full")
    val handlerEntered = CompletableDeferred<Unit>()
    val releaseHandler = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect {
        handlerEntered.complete(Unit)
        releaseHandler.await()
      }
    }
    awaitSubscribers(bus, topic, scope)
    bus.publish(topic, Signal(1), metadata(scope))
    handlerEntered.await()

    var value = 2
    var acceptedCount = 0
    while (true) {
      val result = bus.tryPublish(topic, Signal(value++), metadata(scope))
      if (result == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
      assertTrue("Expected bounded partition admission, got $result", result is DeliveryResult.Accepted)
      assertTrue("Unexpectedly large in-flight buffer", ++acceptedCount <= 4)
    }

    bus.close()
    withTimeout(2_000) {
      while (bus.activeUpstreamCount != 0) yield()
    }
    assertTrue("Closing the bus must not cancel the caller-owned handler", collector.isActive)

    releaseHandler.complete(Unit)
    withTimeout(2_000) { collector.join() }
    assertTrue("The caller-owned collection must complete normally", !collector.isCancelled)
    assertEquals(0, bus.activePartitionCount)
  }

  private suspend fun awaitSubscribers(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scope: ScopeId,
    expected: Int = 1,
  ) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scope) < expected) yield()
    }
  }

  private fun metadata(scope: ScopeId) = EventMetadata(source = "contract-test", scopeId = scope)
}
