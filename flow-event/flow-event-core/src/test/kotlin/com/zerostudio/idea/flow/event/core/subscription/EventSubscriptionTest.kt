package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.subscribe
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatchResult
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatcher
import com.zerostudio.idea.flow.event.core.error.EventErrorHandler
import com.zerostudio.idea.flow.event.core.error.SubscriberFailureAction
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSubscriptionTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun managedSubscriptionDispatchesAndRegistryReleasesIt() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.signal")
    val scopeId = ScopeId("project:subscription")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val registry = SubscriptionRegistry()
    val received = CompletableDeferred<Int>()

    bus.subscribe(topic, scopeId, parent, registry) { received.complete(it.payload.value) }
    awaitSubscribers(bus, topic, scopeId)
    assertEquals(
      DeliveryResult.Accepted(1),
      bus.publish(topic, Signal(27), EventMetadata(source = "test", scopeId = scopeId)),
    )
    assertEquals(27, withTimeout(2_000) { received.await() })

    registry.close()
    awaitNoSubscribers(bus, topic, scopeId)
    parent.cancel()
    bus.close()
  }

  @Test
  fun continuePolicyHandlesFailureAndKeepsSubscriptionActive() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.failure")
    val scopeId = ScopeId("project:failure")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val registry = SubscriptionRegistry()
    val failureSeen = CompletableDeferred<Unit>()
    val received = CompletableDeferred<Int>()

    bus.subscribe(
      topic,
      scopeId,
      parent,
      registry,
      SubscriptionOptions(
        name = "resilient",
        errorHandler = EventErrorHandler {
          failureSeen.complete(Unit)
          SubscriberFailureAction.CONTINUE
        },
      ),
    ) {
      if (it.payload.value == 1) error("handler failure")
      received.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId)

    bus.publish(topic, Signal(1), EventMetadata(source = "test", scopeId = scopeId))
    withTimeout(2_000) { failureSeen.await() }
    bus.publish(topic, Signal(2), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(2, withTimeout(2_000) { received.await() })

    registry.close()
    parent.cancel()
    bus.close()
  }

  @Test
  fun subscriberFailureDoesNotCancelSiblingOrParentScope() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.isolation")
    val scopeId = ScopeId("project:isolation")
    val reportedFailure = CompletableDeferred<Throwable>()
    val parent = CoroutineScope(
      SupervisorJob() + Dispatchers.Default +
        kotlinx.coroutines.CoroutineExceptionHandler { _, failure -> reportedFailure.complete(failure) },
    )
    val registry = SubscriptionRegistry()
    val firstHealthyEvent = CompletableDeferred<Int>()
    val secondHealthyEvent = CompletableDeferred<Int>()

    val failedHandle = bus.subscribe(
      topic,
      scopeId,
      parent,
      registry,
      SubscriptionOptions(name = "failing"),
    ) {
      error("subscriber failure")
    }
    bus.subscribe(topic, scopeId, parent, registry, SubscriptionOptions(name = "healthy")) {
      if (!firstHealthyEvent.isCompleted) firstHealthyEvent.complete(it.payload.value)
      else secondHealthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(10), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(10, withTimeout(2_000) { firstHealthyEvent.await() })
    assertTrue(withTimeout(2_000) { reportedFailure.await() } is com.zerostudio.idea.flow.event.core.error.EventDeliveryException)
    awaitNoSubscribersExcept(bus, topic, scopeId, expected = 1)
    assertTrue(parent.coroutineContext[kotlinx.coroutines.Job]?.isActive == true)

    failedHandle.close()
    bus.publish(topic, Signal(11), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(11, withTimeout(2_000) { secondHealthyEvent.await() })

    registry.close()
    parent.cancel()
    bus.close()
  }

  @Test
  fun subscribeRejectsClosedRegistryInsteadOfReturningAnInactiveHandle() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.closed-registry")
    val scopeId = ScopeId("project:closed-registry")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry().also { it.close() }

    try {
      bus.subscribe(topic, scopeId, parent, registry) { }
      throw AssertionError("Expected subscription registration to fail")
    } catch (expected: IllegalStateException) {
      assertTrue(expected.message.orEmpty().contains("closed"))
    }

    assertTrue(parentJob.isActive)
    assertEquals(0, registry.activeCount)
    parent.cancel()
    bus.close()
  }

  @Test
  fun parentScopeCancellationStopsSubscriptionAndReleasesRegistryEntry() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.parent-cancel")
    val scopeId = ScopeId("project:parent-cancel")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry()

    bus.subscribe(topic, scopeId, parent, registry) {
      kotlinx.coroutines.awaitCancellation()
    }
    awaitSubscribers(bus, topic, scopeId)

    parentJob.cancel()

    awaitNoSubscribers(bus, topic, scopeId)
    withTimeout(2_000) {
      while (registry.activeCount != 0) yield()
    }
    assertTrue(parentJob.isCancelled)
    assertTrue(!registry.isClosed)

    registry.close()
    bus.close()
  }

  @Test
  fun cancellationExceptionFromHandlerCancelsOnlyItsSubscription() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.handler-cancellation")
    val scopeId = ScopeId("project:handler-cancellation")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry()
    val healthyEvent = CompletableDeferred<Int>()

    bus.subscribe(topic, scopeId, parent, registry) {
      throw kotlinx.coroutines.CancellationException("handler requested cancellation")
    }
    bus.subscribe(topic, scopeId, parent, registry) {
      healthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(31), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(31, withTimeout(2_000) { healthyEvent.await() })
    awaitNoSubscribersExcept(bus, topic, scopeId, expected = 1)
    assertTrue(parentJob.isActive)

    registry.close()
    parent.cancel()
    bus.close()
  }

  @Test
  fun cancellationReturnedByCustomDispatcherIsNotReportedAsHandlerFailure() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.dispatcher-cancellation")
    val scopeId = ScopeId("project:dispatcher-cancellation")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry()
    val healthyEvent = CompletableDeferred<Int>()

    bus.subscribe(
      topic,
      scopeId,
      parent,
      registry,
      SubscriptionOptions(
        name = "cancelled-dispatch",
        dispatcher = EventDispatcher {
          EventDispatchResult.Failed(
            kotlinx.coroutines.CancellationException("dispatcher cancelled"),
          )
        },
      ),
    ) { }

    bus.subscribe(topic, scopeId, parent, registry) {
      healthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(37), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(37, withTimeout(2_000) { healthyEvent.await() })
    awaitNoSubscribersExcept(bus, topic, scopeId, expected = 1)
    assertTrue(parentJob.isActive)

    registry.close()
    parent.cancel()
    bus.close()
  }

  @Test
  fun fatalErrorReturnedByCustomDispatcherBypassesContinuePolicy() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.dispatcher-fatal")
    val scopeId = ScopeId("project:dispatcher-fatal")
    val errorHandlerCalled = CompletableDeferred<Unit>()
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry()

    val failedHandle = bus.subscribe(
      topic,
      scopeId,
      parent,
      registry,
      SubscriptionOptions(
        name = "fatal-dispatch",
        dispatcher = EventDispatcher {
          EventDispatchResult.Failed(AssertionError("fatal dispatcher failure"))
        },
        errorHandler = EventErrorHandler {
          errorHandlerCalled.complete(Unit)
          SubscriberFailureAction.CONTINUE
        },
      ),
    ) { }
    val healthyEvent = CompletableDeferred<Int>()
    bus.subscribe(topic, scopeId, parent, registry) {
      healthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(41), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(41, withTimeout(2_000) { healthyEvent.await() })
    awaitNoSubscribersExcept(bus, topic, scopeId, expected = 1)
    withTimeout(2_000) {
      while (registry.activeCount != 1) yield()
    }
    failedHandle.join()

    assertTrue(!errorHandlerCalled.isCompleted)
    assertTrue(parentJob.isActive)

    registry.close()
    parent.cancel()
    bus.close()
  }

  @Test
  fun cancelSubscriptionPolicyStopsOnlyTheFailingSubscriber() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.cancel-policy")
    val scopeId = ScopeId("project:cancel-policy")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)
    val registry = SubscriptionRegistry()
    val healthyEvent = CompletableDeferred<Int>()

    bus.subscribe(
      topic,
      scopeId,
      parent,
      registry,
      SubscriptionOptions(
        name = "cancel-on-failure",
        errorHandler = EventErrorHandler { SubscriberFailureAction.CANCEL_SUBSCRIPTION },
      ),
    ) {
      error("cancel this subscriber")
    }
    bus.subscribe(topic, scopeId, parent, registry) {
      healthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(41), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(41, withTimeout(2_000) { healthyEvent.await() })
    awaitNoSubscribersExcept(bus, topic, scopeId, expected = 1)
    assertTrue(parentJob.isActive)

    registry.close()
    parent.cancel()
    bus.close()
  }

  private suspend fun awaitSubscribers(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scopeId: ScopeId,
    expected: Int = 1,
  ) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) < expected) yield()
    }
  }

  private suspend fun awaitNoSubscribersExcept(bus: InMemoryEventBus, topic: EventTopic<Signal>, scopeId: ScopeId, expected: Int) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) != expected) yield()
    }
  }

  private suspend fun awaitNoSubscribers(bus: InMemoryEventBus, topic: EventTopic<Signal>, scopeId: ScopeId) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) != 0) yield()
    }
  }
}
