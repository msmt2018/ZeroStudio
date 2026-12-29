package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.EventDeliveryOptions
import com.zerostudio.idea.flow.event.core.delivery.OverflowPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryEventBusTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun broadcastsToEveryCollectorInTheSamePartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.broadcast")
    val scope = ScopeId("workspace:broadcast")
    val first = async { bus.events(topic, scope).first() }
    val second = async { bus.events(topic, scope).first() }
    awaitSubscribers(bus, topic, scope, expected = 2)

    assertEquals(
      DeliveryResult.Accepted(2),
      bus.publish(topic, Signal(42), metadata(scope)),
    )
    assertEquals(42, first.await().payload.value)
    assertEquals(42, second.await().payload.value)
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun broadcastsToOneThousandConcurrentCollectors() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("test.large-fanout")
    val scope = ScopeId("workspace:large-fanout")
    val subscribers = List(1_000) {
      async { bus.events(topic, scope).first().payload.value }
    }
    awaitSubscribers(bus, topic, scope, expected = 1_000)

    assertEquals(
      DeliveryResult.Accepted(1_000),
      bus.publish(topic, Signal(1_000), metadata(scope)),
    )
    assertEquals(List(1_000) { 1_000 }, subscribers.awaitAll())
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun oneFailingCollectorDoesNotAffectOtherCollectors() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.subscriber-failure")
    val scope = ScopeId("workspace:subscriber-failure")
    val healthy = async { bus.events(topic, scope).first() }
    val failing = async {
      try {
        bus.events(topic, scope).collect {
          throw IllegalStateException("consumer failure")
        }
        "unexpected completion"
      } catch (failure: IllegalStateException) {
        failure.message
      }
    }
    awaitSubscribers(bus, topic, scope, expected = 2)

    assertEquals(
      DeliveryResult.Accepted(2),
      bus.publish(topic, Signal(7), metadata(scope)),
    )
    assertEquals("consumer failure", failing.await())
    assertEquals(7, healthy.await().payload.value)
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun isolatesDifferentScopes() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.scope")
    val firstScope = ScopeId("project:first")
    val secondScope = ScopeId("project:second")
    val first = async { bus.events(topic, firstScope).first() }
    val second = async { bus.events(topic, secondScope).first() }
    awaitSubscribers(bus, topic, firstScope)
    awaitSubscribers(bus, topic, secondScope)

    bus.publish(topic, Signal(1), metadata(firstScope))
    bus.publish(topic, Signal(2), metadata(secondScope))

    assertEquals(1, first.await().payload.value)
    assertEquals(2, second.await().payload.value)
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun publishingWithoutSubscribersDoesNotAllocateAPartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.no-subscribers")
    val scope = ScopeId("document:closed")

    assertEquals(DeliveryResult.NoSubscribers, bus.publish(topic, Signal(1), metadata(scope)))
    assertEquals(DeliveryResult.NoSubscribers, bus.tryPublish(topic, Signal(2), metadata(scope)))
    assertEquals(0, bus.activePartitionCount())
    bus.close()
  }

  @Test
  fun cancellingLastCollectorReleasesPartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.release")
    val scope = ScopeId("document:release")
    val collector = launch { bus.events(topic, scope).collect { awaitCancellation() } }
    awaitSubscribers(bus, topic, scope)

    collector.cancelAndJoin()
    awaitNoPartitions(bus)
    assertEquals(0, bus.subscriberCount(topic, scope))
    bus.close()
  }

  @Test
  fun closeCompletesActiveCollectionsWithoutCancellingTheirOwnerJobs() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.close")
    val scope = ScopeId("workspace:close")
    val completed = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect { }
      completed.complete(Unit)
    }
    awaitSubscribers(bus, topic, scope)

    bus.close()
    withTimeout(10_000) { completed.await() }
    collector.join()

    assertTrue(collector.isCompleted)
    assertFalse(collector.isCancelled)
  }

  @Test
  fun closedBusRejectsPublishingAndNewCollections() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.closed")
    val scope = ScopeId("workspace:closed")
    bus.close()

    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.publish(topic, Signal(1), metadata(scope)),
    )
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublish(topic, Signal(2), metadata(scope)),
    )

    val mismatchedTopic = EventTopic.of<Signal>("test.closed-schema", schemaVersion = 2)
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.publish(mismatchedTopic, Signal(3), metadata(scope)),
    )
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublish(mismatchedTopic, Signal(4), metadata(scope)),
    )
    try {
      bus.events(topic, scope).collect { }
      throw AssertionError("Expected collection on a closed bus to fail")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("closed"))
    }
  }

  @Test
  fun concurrentPublishersReceiveContiguousPartitionSequences() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 128))
    val topic = EventTopic.of<Signal>("test.sequence")
    val scope = ScopeId("document:sequence")
    val received = async { bus.events(topic, scope).take(100).toList() }
    awaitSubscribers(bus, topic, scope)

    val results = (0 until 100).map { value ->
      async { bus.publish(topic, Signal(value), metadata(scope)) }
    }.map { it.await() }

    assertTrue(results.all { it is DeliveryResult.Accepted })
    assertEquals((0L until 100L).toList(), received.await().mapNotNull { it.metadata.sequence?.value })
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun tryPublishRejectsWhenTheSharedBufferIsFull() = runBlocking {
    val bus = InMemoryEventBus(EventDeliveryOptions(bufferCapacity = 1))
    val topic = EventTopic.of<Signal>("test.backpressure")
    val scope = ScopeId("workspace:backpressure")
    val received = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect {
        received.complete(Unit)
        awaitCancellation()
      }
    }
    awaitSubscribers(bus, topic, scope)

    assertTrue(bus.publish(topic, Signal(1), metadata(scope)) is DeliveryResult.Accepted)
    received.await()

    // The first event is being processed by the slow collector. Exactly one additional
    // event fits in the configured partition buffer; the next admission must be rejected.
    assertEquals(
      DeliveryResult.Accepted(1),
      bus.tryPublish(topic, Signal(2), metadata(scope)),
    )
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.BUFFER_FULL),
      bus.tryPublish(topic, Signal(3), metadata(scope)),
    )

    collector.cancelAndJoin()
    bus.close()
  }

  @Test
  fun deliveryOptionsRejectUnsupportedBusGuarantees() {
    assertThrows(IllegalArgumentException::class.java) {
      InMemoryEventBus(EventDeliveryOptions(overflow = OverflowPolicy.DROP_LATEST))
    }
    assertThrows(IllegalArgumentException::class.java) {
      InMemoryEventBus(EventDeliveryOptions(replay = 1))
    }
  }

  @Test
  fun slowestCollectorAppliesSharedBackpressureWithoutBlockingOtherPartitions() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("test.multi-subscriber-backpressure")
    val scope = ScopeId("workspace:multi-subscriber-backpressure")
    val isolatedScope = ScopeId("workspace:isolated-partition")
    val slowCollectorEntered = CompletableDeferred<Unit>()
    val releaseSlowCollector = CompletableDeferred<Unit>()
    val fastValues = ArrayList<Int>()
    val fastCollector = launch(start = CoroutineStart.UNDISPATCHED) {
      bus.events(topic, scope).collect { fastValues += it.payload.value }
    }
    val slowCollector = launch(start = CoroutineStart.UNDISPATCHED) {
      bus.events(topic, scope).collect { envelope ->
        if (envelope.payload.value == 1) {
          slowCollectorEntered.complete(Unit)
          releaseSlowCollector.await()
        }
      }
    }
    val isolatedCollector = async(start = CoroutineStart.UNDISPATCHED) {
      bus.events(topic, isolatedScope).first()
    }
    awaitSubscribers(bus, topic, scope, expected = 2)
    awaitSubscribers(bus, topic, isolatedScope)

    assertEquals(DeliveryResult.Accepted(2), bus.publish(topic, Signal(1), metadata(scope)))
    slowCollectorEntered.await()
    assertEquals(DeliveryResult.Accepted(2), bus.publish(topic, Signal(2), metadata(scope)))

    val blockedPublisher = async(start = CoroutineStart.UNDISPATCHED) {
      bus.publish(topic, Signal(3), metadata(scope))
    }
    yield()
    assertTrue("A slow subscriber must apply backpressure to the shared partition", blockedPublisher.isActive)

    assertEquals(
      DeliveryResult.Accepted(1),
      bus.publish(topic, Signal(9), metadata(isolatedScope)),
    )
    assertEquals(9, isolatedCollector.await().payload.value)

    releaseSlowCollector.complete(Unit)
    assertEquals(DeliveryResult.Accepted(2), withTimeout(2_000) { blockedPublisher.await() })
    assertTrue(fastValues.containsAll(listOf(1, 2, 3)))

    fastCollector.cancelAndJoin()
    slowCollector.cancelAndJoin()
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun cancellingBackpressuredPublisherReleasesPartitionMutex() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("test.publisher-cancellation")
    val scope = ScopeId("workspace:publisher-cancellation")
    val received = CompletableDeferred<Unit>()
    val collector = launch {
      bus.events(topic, scope).collect {
        received.complete(Unit)
        awaitCancellation()
      }
    }
    awaitSubscribers(bus, topic, scope)

    bus.publish(topic, Signal(1), metadata(scope))
    received.await()
    bus.publish(topic, Signal(2), metadata(scope))
    // One event may be in the rendezvous hand-off to the downstream collector while the
    // configured SharedFlow buffer independently retains one additional event.
    assertTrue(bus.publish(topic, Signal(3), metadata(scope)) is DeliveryResult.Accepted)

    val blockedPublisher = launch(start = CoroutineStart.UNDISPATCHED) {
      bus.publish(topic, Signal(4), metadata(scope))
    }
    assertTrue(blockedPublisher.isActive)

    blockedPublisher.cancelAndJoin()
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.BUFFER_FULL),
      bus.tryPublish(topic, Signal(5), metadata(scope)),
    )

    collector.cancelAndJoin()
    bus.close()
  }

  @Test
  fun failingSubscriptionDoesNotCancelSiblingSubscriptionsOrOwnerScope() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.supervised-subscriptions")
    val scope = ScopeId("workspace:supervised-subscriptions")
    val ownerJob = Job(coroutineContext[Job])
    val failure = CompletableDeferred<Throwable>()
    val received = CompletableDeferred<Int>()
    val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
      failure.complete(throwable)
    }
    val ownerScope = CoroutineScope(coroutineContext + ownerJob + exceptionHandler)

    val failing = bus.subscribeIn(topic, scope, ownerScope) {
      throw IllegalStateException("isolated subscriber failure")
    }
    val healthy = bus.subscribeIn(topic, scope, ownerScope) {
      received.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scope, expected = 2)

    assertEquals(
      DeliveryResult.Accepted(2),
      bus.publish(topic, Signal(73), metadata(scope)),
    )
    assertEquals("isolated subscriber failure", failure.await().message)
    assertEquals(73, received.await())
    assertTrue(ownerJob.isActive)

    failing.close()
    healthy.close()
    ownerJob.cancelAndJoin()
    awaitNoPartitions(bus)
    bus.close()
  }

  @Test
  fun subscriptionHandleCancelsOnlyItsCollection() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.subscription-handle")
    val scope = ScopeId("workspace:subscription-handle")
    val handle = bus.subscribeIn(topic, scope, this) { }
    awaitSubscribers(bus, topic, scope)

    handle.close()
    handle.close()
    handle.cancelAndJoin()
    awaitNoPartitions(bus)

    assertTrue(handle.isCompleted)
    assertTrue(coroutineContext[Job]?.isActive == true)
    bus.close()
  }

  @Test
  fun subscriptionRequiresAnOwnerJob() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.owner-job-required")
    val scope = ScopeId("workspace:owner-job-required")
    val ownerScope = object : CoroutineScope {
      override val coroutineContext = EmptyCoroutineContext
    }

    try {
      bus.subscribeIn(topic, scope, ownerScope) { }
      throw AssertionError("Expected a scope without a Job to be rejected")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("must contain a Job"))
    }

    assertEquals(0, bus.activePartitionCount())
    bus.close()
  }

  @Test
  fun parentScopeCancellationReleasesSubscriptionPartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.parent-cancellation")
    val scope = ScopeId("workspace:parent-cancellation")
    val parentJob = Job(coroutineContext[Job])
    val ownerScope = CoroutineScope(coroutineContext + parentJob)

    bus.subscribeIn(topic, scope, ownerScope) { }
    awaitSubscribers(bus, topic, scope)

    parentJob.cancelAndJoin()
    awaitNoPartitions(bus)
    assertEquals(0, bus.subscriberCount(topic, scope))
    bus.close()
  }

  @Test
  fun enforcesTopicSchemaAcrossDifferentScopes() = runBlocking {
    data class OtherSignal(val value: String) : Event

    val bus = InMemoryEventBus()
    val firstScope = ScopeId("project:schema-first")
    val secondScope = ScopeId("project:schema-second")
    val firstTopic = EventTopic.of<Signal>("test.global-topic-schema")
    val incompatibleTopic = EventTopic.of<OtherSignal>("test.global-topic-schema")
    val collector = launch { bus.events(firstTopic, firstScope).collect { } }
    awaitSubscribers(bus, firstTopic, firstScope)

    try {
      bus.events(incompatibleTopic, secondScope).collect { }
      throw AssertionError("Expected topic schema conflict across scopes")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("already registered"))
    } finally {
      collector.cancelAndJoin()
      awaitNoPartitions(bus)
      bus.close()
    }
  }

  @Test
  fun rejectsTopicIdReusedWithDifferentPayloadClassWhilePartitionIsActive() = runBlocking {
    data class OtherSignal(val value: String) : Event

    val bus = InMemoryEventBus()
    val scope = ScopeId("workspace:schema")
    val firstTopic = EventTopic.of<Signal>("test.schema")
    val incompatibleTopic = EventTopic.of<OtherSignal>("test.schema")
    val collector = launch { bus.events(firstTopic, scope).collect { } }
    awaitSubscribers(bus, firstTopic, scope)

    try {
      bus.events(incompatibleTopic, scope).collect { }
      throw AssertionError("Expected incompatible topic schema to fail")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("already registered"))
    } finally {
      collector.cancelAndJoin()
      bus.close()
    }
  }

  @Test
  fun rejectsTopicSchemaVersionChangeAcrossScopesWhileAnyPartitionIsActive() = runBlocking {
    val bus = InMemoryEventBus()
    val firstScope = ScopeId("project:schema-version-first")
    val secondScope = ScopeId("project:schema-version-second")
    val versionOne = EventTopic.of<Signal>("test.schema-version", schemaVersion = 1)
    val versionTwo = EventTopic.of<Signal>("test.schema-version", schemaVersion = 2)
    val collector = launch { bus.events(versionOne, firstScope).collect { } }
    awaitSubscribers(bus, versionOne, firstScope)

    try {
      bus.events(versionTwo, secondScope).collect { }
      throw AssertionError("Expected topic schema-version conflict across scopes")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("schema 1"))
    } finally {
      collector.cancelAndJoin()
      awaitNoPartitions(bus)
      bus.close()
    }
  }

  @Test
  fun rejectsMetadataSchemaVersionMismatchBeforeAdmission() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("test.metadata-schema-version", schemaVersion = 2)
    val scope = ScopeId("workspace:metadata-schema-version")

    try {
      bus.publish(topic, Signal(1), metadata(scope))
      throw AssertionError("Expected publish metadata schema-version mismatch")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("does not match"))
    }

    try {
      bus.tryPublish(topic, Signal(2), metadata(scope))
      throw AssertionError("Expected tryPublish metadata schema-version mismatch")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("does not match"))
    } finally {
      bus.close()
    }
  }


  @Test
  fun tryPublishRejectsRuntimePayloadMismatchAcrossErasedGenericBoundary() = runBlocking {
    data class OtherSignal(val value: String) : Event

    val bus = InMemoryEventBus()
    val scope = ScopeId("workspace:erased-payload")
    val signalTopic = EventTopic.of<Signal>("test.erased-payload")
    @Suppress("UNCHECKED_CAST")
    val erasedTopic = signalTopic as EventTopic<Event>

    try {
      bus.tryPublish(erasedTopic, OtherSignal("wrong"), metadata(scope))
      throw AssertionError("Expected runtime payload class mismatch to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("does not match topic"))
    }

    assertEquals(0, bus.activePartitionCount())
    bus.close()
  }

  @Test
  fun closingBusUnblocksPublisherSuspendedByFullPartitionBuffer() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("test.close-unblocks-publisher")
    val scope = ScopeId("workspace:close-unblocks-publisher")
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

    val blockedPublisher = async(start = CoroutineStart.UNDISPATCHED) {
      bus.publish(topic, Signal(value), metadata(scope))
    }
    assertTrue("The publisher must be suspended by the full partition buffer", blockedPublisher.isActive)

    bus.close()
    assertEquals(
      DeliveryResult.Rejected(RejectionReason.CLOSED),
      withTimeout(2_000) { blockedPublisher.await() },
    )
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
  fun cancellingBlockedPublisherCancelsEmitterAndReleasesPartitionMutex() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("test.cancel-blocked-publisher")
    val scope = ScopeId("workspace:cancel-blocked-publisher")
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
    while (true) {
      val result = bus.tryPublish(topic, Signal(value++), metadata(scope))
      if (result == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
      assertTrue("Expected bounded partition admission, got $result", result is DeliveryResult.Accepted)
    }

    val blockedPublisher = launch(start = CoroutineStart.UNDISPATCHED) {
      bus.publish(topic, Signal(value), metadata(scope))
    }
    assertTrue("The publisher must be suspended by the full partition buffer", blockedPublisher.isActive)

    blockedPublisher.cancelAndJoin()
    assertTrue("The publisher cancellation must remain observable", blockedPublisher.isCancelled)
    assertEquals(0, bus.activePublisherCount(scope))
    assertEquals(
      "Cancelling a publisher must release the partition admission mutex",
      DeliveryResult.Rejected(RejectionReason.BUFFER_FULL),
      bus.tryPublish(topic, Signal(value + 2), metadata(scope)),
    )

    bus.close()
    releaseHandler.complete(Unit)
    withTimeout(2_000) { collector.join() }
    assertFalse("The collector owner Job must not be cancelled by bus close", collector.isCancelled)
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

  private suspend fun awaitNoPartitions(bus: InMemoryEventBus) {
    withTimeout(2_000) {
      while (bus.activePartitionCount() != 0) yield()
    }
  }

  private fun metadata(scope: ScopeId) =
    EventMetadata(source = "flow-event-core-test", scopeId = scope)
}
