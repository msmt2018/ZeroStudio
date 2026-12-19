package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScopedEventBusTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun rejectsConflictingTypedTopologyWhenExactPartitionAlreadyExists() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.topology.existing-partition")
    val firstRoot = scope("topology-root-a", EventScopeType.APPLICATION)
    val secondRoot = scope("topology-root-b", EventScopeType.APPLICATION)
    val registeredScope = scope("topology-shared-child", EventScopeType.PROJECT, firstRoot)
    val conflictingScope = scope("topology-shared-child", EventScopeType.PROJECT, secondRoot)
    val collector = launch {
      bus.eventsScoped(topic, registeredScope, EventScopeMatcher.Mode.EXACT).collect { }
    }
    awaitSubscribers(bus, topic, registeredScope to EventScopeMatcher.Mode.EXACT)

    try {
      bus.eventsScoped(topic, conflictingScope, EventScopeMatcher.Mode.EXACT).collect { }
      throw AssertionError("Expected conflicting scope ancestry to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("Conflicting scope topology"))
    }

    assertEquals(1, bus.subscriberCount(topic, registeredScope, EventScopeMatcher.Mode.EXACT))
    collector.cancelAndJoin()
    awaitPartitions(bus, 0)
    bus.close()
  }

  @Test
  fun routesToAllMatchingAncestorsWithoutCrossingSiblingScopes() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.route.ancestors")
    val application = scope("app", EventScopeType.APPLICATION)
    val workspace = scope("workspace", EventScopeType.WORKSPACE, application)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    val document = scope("document", EventScopeType.DOCUMENT, project)
    val editor = scope("editor", EventScopeType.EDITOR_INSTANCE, document)
    val siblingProject = scope("sibling-project", EventScopeType.PROJECT, workspace)

    val appEvent = async {
      bus.eventsScoped(topic, application, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    val projectEvent = async {
      bus.eventsScoped(topic, project, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    val documentEvent = async {
      bus.eventsScoped(topic, document, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    val siblingEvent = async {
      bus.eventsScoped(topic, siblingProject, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    awaitSubscribers(
      bus, topic,
      application to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      project to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      document to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      siblingProject to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
    )

    assertEquals(
      ScopedDeliveryResult.Accepted(3),
      bus.publishScoped(topic, Signal(42), editor, metadata(editor.id)),
    )
    assertEquals(42, withTimeout(2_000) { appEvent.await() }.payload.value)
    assertEquals(42, withTimeout(2_000) { projectEvent.await() }.payload.value)
    assertEquals(42, withTimeout(2_000) { documentEvent.await() }.payload.value)
    assertTrue(!siblingEvent.isCompleted)

    siblingEvent.cancelAndJoin()
    awaitPartitions(bus, 0)
    bus.close()
  }

  @Test
  fun legacyScopeIdPublisherRetainsExactScopeSemantics() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.route.legacy")
    val workspace = scope("workspace", EventScopeType.WORKSPACE)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    val parentEvent = async {
      bus.eventsScoped(topic, workspace, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    val exactEvent = async { bus.events(topic, project.id).first() }
    awaitSubscribers(
      bus, topic,
      workspace to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      project to EventScopeMatcher.Mode.EXACT,
    )

    bus.publish(topic, Signal(7), metadata(project.id))

    assertEquals(7, withTimeout(2_000) { exactEvent.await() }.payload.value)
    assertTrue(!parentEvent.isCompleted)

    parentEvent.cancelAndJoin()
    awaitPartitions(bus, 0)
    bus.close()
  }

  @Test
  fun legacyAndTypedExactSubscriptionsShareOneScopeWithoutSyntheticTopologyConflicts() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.route.legacy-typed-interoperability")
    val workspace = scope("shared-legacy-workspace", EventScopeType.WORKSPACE)
    val typedScope = scope("shared-legacy-typed", EventScopeType.PROJECT, workspace)
    val parentEvent = async {
      bus.eventsScoped(topic, workspace, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).first()
    }
    val legacyEvents = async {
      bus.events(topic, typedScope.id).take(2).toList()
    }
    val typedEvents = async {
      bus.eventsScoped(topic, typedScope, EventScopeMatcher.Mode.EXACT).take(2).toList()
    }

    awaitSubscribers(
      bus,
      topic,
      typedScope to EventScopeMatcher.Mode.EXACT,
    )
    withTimeout(2_000L) {
      while (bus.subscriberCount(topic, typedScope.id) < 2) yield()
    }

    assertEquals(
      ScopedDeliveryResult.Accepted(3),
      bus.publishScoped(topic, Signal(11), typedScope, metadata(typedScope.id)),
    )
    assertEquals(
      com.zerostudio.idea.flow.event.core.delivery.DeliveryResult.Accepted(2),
      bus.publish(topic, Signal(12), metadata(typedScope.id)),
    )

    assertEquals(listOf(11, 12), legacyEvents.await().map { it.payload.value })
    assertEquals(listOf(11, 12), typedEvents.await().map { it.payload.value })
    assertEquals(11, parentEvent.await().payload.value)
    awaitPartitions(bus, 0)
    bus.close()
  }

  @Test
  fun managedHierarchicalSubscriptionCanBeCancelledAndReleasesItsPartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.subscription.lifecycle")
    val application = scope("app", EventScopeType.APPLICATION)
    val project = scope("project", EventScopeType.PROJECT, application)
    val document = scope("document", EventScopeType.DOCUMENT, project)
    val ownerJob = SupervisorJob(coroutineContext[kotlinx.coroutines.Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val received = CompletableDeferred<Int>()

    val handle = bus.subscribeIn(
      topic = topic,
      subscriptionScope = project,
      mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ownerScope = ownerScope,
      options = SubscriptionOptions(),
    ) { envelope ->
      received.complete(envelope.payload.value)
    }
    awaitSubscribers(bus, topic, project to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS)

    assertEquals(
      ScopedDeliveryResult.Accepted(1),
      bus.publishScoped(topic, Signal(19), document, metadata(document.id)),
    )
    assertEquals(19, withTimeout(2_000) { received.await() })

    handle.cancelAndJoin()
    awaitPartitions(bus, 0)
    assertTrue(handle.isCompleted)
    ownerJob.cancelAndJoin()
    bus.close()
  }

  @Test
  fun tryPublishReportsPartialFanOutWhenOneIndependentPartitionIsFull() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("scoped.delivery.partial")
    val workspace = scope("workspace", EventScopeType.WORKSPACE)
    val project = scope("project", EventScopeType.PROJECT, workspace)
    val ownerJob = SupervisorJob(coroutineContext[kotlinx.coroutines.Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val slowStarted = CompletableDeferred<Unit>()
    val releaseSlow = CompletableDeferred<Unit>()
    val fastReceived = Channel<Int>(Channel.UNLIMITED)

    val slow = bus.subscribeIn(
      topic = topic,
      subscriptionScope = workspace,
      mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ownerScope = ownerScope,
      options = SubscriptionOptions(),
    ) { envelope ->
      if (envelope.payload.value == 1) {
        slowStarted.complete(Unit)
        releaseSlow.await()
      }
    }
    val fast = bus.subscribeIn(
      topic = topic,
      subscriptionScope = project,
      ownerScope = ownerScope,
    ) { envelope ->
      fastReceived.send(envelope.payload.value)
    }
    awaitSubscribers(
      bus, topic,
      workspace to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      project to EventScopeMatcher.Mode.EXACT,
    )

    assertEquals(
      ScopedDeliveryResult.Accepted(2),
      bus.publishScoped(topic, Signal(1), project, metadata(project.id)),
    )
    slowStarted.await()
    assertEquals(1, withTimeout(2_000) { fastReceived.receive() })

    assertEquals(
      ScopedDeliveryResult.Accepted(2),
      bus.tryPublishScoped(topic, Signal(2), project, metadata(project.id)),
    )
    assertEquals(2, withTimeout(2_000) { fastReceived.receive() })

    // The slow collector has one event in flight in its downstream callback. The configured
    // SharedFlow extra capacity is additional to that in-flight event, so the next event fills
    // the buffer and only the following event is rejected.
    assertEquals(
      ScopedDeliveryResult.Accepted(2),
      bus.tryPublishScoped(topic, Signal(3), project, metadata(project.id)),
    )
    assertEquals(3, withTimeout(2_000) { fastReceived.receive() })

    assertEquals(
      ScopedDeliveryResult.PartiallyAccepted(
        acceptedSubscriberCount = 1,
        rejectedPartitionCount = 1,
        rejectionReason = RejectionReason.BUFFER_FULL,
      ),
      bus.tryPublishScoped(topic, Signal(4), project, metadata(project.id)),
    )
    assertEquals(4, withTimeout(2_000) { fastReceived.receive() })

    releaseSlow.complete(Unit)
    slow.cancelAndJoin()
    fast.cancelAndJoin()
    ownerJob.cancelAndJoin()
    awaitPartitions(bus, 0)
    bus.close()
  }


  @Test
  fun closeDuringSuspendedScopedFanOutReportsAcceptedAndClosedPartitions() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    val topic = EventTopic.of<Signal>("scoped.delivery.close-partial")
    val workspace = scope("workspace-close-partial", EventScopeType.WORKSPACE)
    val project = scope("project-close-partial", EventScopeType.PROJECT, workspace)
    val ownerJob = SupervisorJob(coroutineContext[kotlinx.coroutines.Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val slowStarted = CompletableDeferred<Unit>()
    val releaseSlow = CompletableDeferred<Unit>()
    val fastReceived = Channel<Int>(capacity = 8)

    val slow = bus.subscribeIn(
      topic = topic,
      subscriptionScope = workspace,
      mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ownerScope = ownerScope,
      options = SubscriptionOptions(),
    ) { envelope ->
      if (envelope.payload.value == 1) {
        slowStarted.complete(Unit)
        releaseSlow.await()
      }
    }
    val fast = bus.subscribeIn(
      topic = topic,
      subscriptionScope = project,
      ownerScope = ownerScope,
    ) { envelope ->
      fastReceived.send(envelope.payload.value)
    }
    awaitSubscribers(
      bus, topic,
      workspace to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      project to EventScopeMatcher.Mode.EXACT,
    )

    assertEquals(
      ScopedDeliveryResult.Accepted(2),
      bus.publishScoped(topic, Signal(1), project, metadata(project.id)),
    )
    slowStarted.await()
    assertEquals(1, withTimeout(2_000) { fastReceived.receive() })

    var nextValue = 2
    var saturated = false
    repeat(8) {
      if (!saturated) {
        val result = bus.tryPublishScoped(topic, Signal(nextValue), project, metadata(project.id))
        assertTrue(
          "Unexpected scoped admission result while filling the slow partition: $result",
          result == ScopedDeliveryResult.Accepted(2) ||
            result == ScopedDeliveryResult.PartiallyAccepted(
              acceptedSubscriberCount = 1,
              rejectedPartitionCount = 1,
              rejectionReason = RejectionReason.BUFFER_FULL,
            ),
        )
        assertEquals(nextValue, withTimeout(2_000) { fastReceived.receive() })
        saturated = result is ScopedDeliveryResult.PartiallyAccepted
        nextValue++
      }
    }
    assertTrue("The slow partition must reach its bounded capacity", saturated)

    val blockedResult = CompletableDeferred<ScopedDeliveryResult>()
    val blockedPublisher = launch(start = CoroutineStart.UNDISPATCHED) {
      blockedResult.complete(
        bus.publishScoped(topic, Signal(nextValue), project, metadata(project.id)),
      )
    }
    assertEquals(nextValue, withTimeout(2_000) { fastReceived.receive() })
    assertTrue("The publisher must now be suspended on the slow partition", blockedPublisher.isActive)

    bus.close()
    assertEquals(
      ScopedDeliveryResult.PartiallyAccepted(
        acceptedSubscriberCount = 1,
        rejectedPartitionCount = 1,
        rejectionReason = RejectionReason.CLOSED,
      ),
      withTimeout(2_000) { blockedResult.await() },
    )

    releaseSlow.complete(Unit)
    slow.cancelAndJoin()
    fast.cancelAndJoin()
    ownerJob.cancelAndJoin()
  }

  @Test
  fun concurrentCloseCallsReleaseEveryScopedPartitionIdempotently() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("scoped.lifecycle.concurrent-close")
    val workspace = scope("workspace-concurrent-close", EventScopeType.WORKSPACE)
    val firstProject = scope("project-concurrent-close-a", EventScopeType.PROJECT, workspace)
    val secondProject = scope("project-concurrent-close-b", EventScopeType.PROJECT, workspace)
    val ownerJob = SupervisorJob(coroutineContext[kotlinx.coroutines.Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)

    val collectors = listOf(
      ownerScope.launch {
        bus.eventsScoped(topic, workspace, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS).collect { }
      },
      ownerScope.launch {
        bus.eventsScoped(topic, firstProject, EventScopeMatcher.Mode.EXACT).collect { }
      },
      ownerScope.launch {
        bus.eventsScoped(topic, secondProject, EventScopeMatcher.Mode.EXACT).collect { }
      },
    )
    awaitSubscribers(
      bus,
      topic,
      workspace to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      firstProject to EventScopeMatcher.Mode.EXACT,
      secondProject to EventScopeMatcher.Mode.EXACT,
    )
    assertEquals(3, bus.activePartitionCount)
    assertEquals(3, bus.activeUpstreamCount)

    // close() is a public, thread-safe lifecycle boundary. Concurrent callers must all observe
    // the same terminal state while every registered upstream is released exactly once.
    val closeCalls = List(8) {
      async(Dispatchers.Default) { bus.close() }
    }
    closeCalls.forEach { it.await() }
    collectors.forEach { withTimeout(2_000) { it.join() } }

    assertEquals(0, bus.activeUpstreamCount)
    assertEquals(0, bus.activePartitionCount)
    assertTrue("Closing the bus must not cancel the subscription owner", ownerJob.isActive)
    assertEquals(
      ScopedDeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.tryPublishScoped(topic, Signal(1), firstProject, metadata(firstProject.id)),
    )
    assertEquals(
      ScopedDeliveryResult.Rejected(RejectionReason.CLOSED),
      bus.publishScoped(topic, Signal(2), secondProject, metadata(secondProject.id)),
    )

    // Repeated close remains harmless after all upstream collections have completed.
    bus.close()
    ownerJob.cancelAndJoin()
  }

  @Test
  fun concurrentPublishersDeliverEveryEventToEveryMatchingPartition() = runBlocking {
    val bus = InMemoryEventBus(BufferPolicy(capacity = 1_024))
    val topic = EventTopic.of<Signal>("scoped.delivery.concurrent-publishers")
    val workspace = scope("workspace-concurrent-publishers", EventScopeType.WORKSPACE)
    val project = scope("project-concurrent-publishers", EventScopeType.PROJECT, workspace)
    val ownerJob = SupervisorJob(coroutineContext[kotlinx.coroutines.Job])
    val ownerScope = CoroutineScope(coroutineContext + ownerJob)
    val workspaceReceived = Channel<Int>(Channel.UNLIMITED)
    val projectReceived = Channel<Int>(Channel.UNLIMITED)

    val workspaceCollector = ownerScope.launch {
      bus.eventsScoped(
        topic,
        workspace,
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      ).collect { workspaceReceived.send(it.payload.value) }
    }
    val projectCollector = ownerScope.launch {
      bus.eventsScoped(topic, project, EventScopeMatcher.Mode.EXACT)
        .collect { projectReceived.send(it.payload.value) }
    }
    awaitSubscribers(
      bus,
      topic,
      workspace to EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
      project to EventScopeMatcher.Mode.EXACT,
    )

    val producerCount = 4
    val eventsPerProducer = 250
    val expected = (0 until producerCount).flatMap { producer ->
      (0 until eventsPerProducer).map { sequence -> producer * eventsPerProducer + sequence }
    }.toSet()

    val producers = List(producerCount) { producer ->
      launch(Dispatchers.Default) {
        repeat(eventsPerProducer) { sequence ->
          val result = bus.publishScoped(
            topic,
            Signal(producer * eventsPerProducer + sequence),
            project,
            metadata(project.id),
          )
          assertEquals(ScopedDeliveryResult.Accepted(2), result)
        }
      }
    }
    producers.forEach { it.join() }

    val workspaceValues = List(expected.size) {
      withTimeout(5_000) { workspaceReceived.receive() }
    }
    val projectValues = List(expected.size) {
      withTimeout(5_000) { projectReceived.receive() }
    }
    assertEquals(expected, workspaceValues.toSet())
    assertEquals(expected, projectValues.toSet())
    assertEquals(expected.size, workspaceValues.distinct().size)
    assertEquals(expected.size, projectValues.distinct().size)

    workspaceCollector.cancelAndJoin()
    projectCollector.cancelAndJoin()
    ownerJob.cancelAndJoin()
    awaitPartitions(bus, 0)
    bus.close()
  }

  private suspend fun awaitSubscribers(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    vararg registrations: Pair<EventScope, EventScopeMatcher.Mode>,
  ) {
    withTimeout(2_000) {
      while (registrations.any { (scope, mode) -> bus.subscriberCount(topic, scope, mode) == 0 }) {
        yield()
      }
    }
  }

  private suspend fun awaitPartitions(bus: InMemoryEventBus, expected: Int) {
    withTimeout(2_000) {
      while (bus.activePartitionCount() != expected) yield()
    }
  }

  private fun scope(
    id: String,
    type: EventScopeType,
    parent: EventScope? = null,
  ) = EventScope(ScopeId(id), type, parent)

  private fun metadata(scopeId: ScopeId) =
    EventMetadata(source = "scoped-event-bus-test", scopeId = scopeId)
}
