package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.error.EventErrorHandler
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventSubscriptionTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun managedSubscriptionDispatchesAndCloseReleasesUpstream() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.signal")
    val scopeId = ScopeId("project:subscription")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val received = CompletableDeferred<Int>()

    val handle = bus.subscribeIn(topic, scopeId, parent) {
      received.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId)

    bus.publish(topic, Signal(27), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(27, withTimeout(2_000) { received.await() })

    handle.cancelAndJoin()
    awaitNoSubscribers(bus, topic, scopeId)
    assertTrue(handle.isCompleted)
    parent.cancel()
    bus.close()
  }

  @Test
  fun lazySubscriptionStartsOnlyWhenExplicitlyRequested() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.lazy")
    val scopeId = ScopeId("project:lazy")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val received = CompletableDeferred<Int>()

    val handle = bus.subscribeIn(
      topic = topic,
      scopeId = scopeId,
      ownerScope = parent,
      options = SubscriptionOptions(start = CoroutineStart.LAZY),
    ) {
      received.complete(it.payload.value)
    }

    assertFalse(handle.isActive)
    assertFalse(handle.isCompleted)
    assertEquals(0, bus.subscriberCount(topic, scopeId))
    assertTrue(handle.start())
    assertFalse(handle.start())
    awaitSubscribers(bus, topic, scopeId)

    bus.publish(topic, Signal(41), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(41, withTimeout(2_000) { received.await() })

    handle.cancelAndJoin()
    assertFalse(handle.start())
    awaitNoSubscribers(bus, topic, scopeId)
    parent.cancel()
    bus.close()
  }

  @Test
  fun undispatchedSubscriptionRegistersBeforeSubscribeInReturns() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.undispatched")
    val scopeId = ScopeId("project:undispatched")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val handle = bus.subscribeIn(
      topic = topic,
      scopeId = scopeId,
      ownerScope = parent,
      options = SubscriptionOptions(start = CoroutineStart.UNDISPATCHED),
    ) { }

    assertEquals(1, bus.subscriberCount(topic, scopeId))
    handle.cancelAndJoin()
    parent.cancel()
    bus.close()
  }

  @Test
  fun completionCallbackRunsExactlyOnceForTerminalSubscription() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.completion-callback")
    val scopeId = ScopeId("project:completion-callback")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val callback = CompletableDeferred<Throwable?>()
    val handle = bus.subscribeIn(topic, scopeId, parent) { }

    handle.invokeOnCompletion { cause -> callback.complete(cause) }
    handle.cancelAndJoin()

    val cause = withTimeout(2_000L) { callback.await() }
    assertTrue(cause is kotlinx.coroutines.CancellationException)
    parent.cancel()
    bus.close()
  }

  @Test
  fun continuePolicyReportsFailureAndProcessesFollowingEvents() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.failure")
    val scopeId = ScopeId("project:failure")
    val parent = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val failureSeen = CompletableDeferred<String>()
    val received = CompletableDeferred<Int>()

    val handle = bus.subscribeIn(
      topic = topic,
      scopeId = scopeId,
      ownerScope = parent,
      options = SubscriptionOptions(
        failurePolicy = SubscriptionFailurePolicy.CONTINUE,
        errorHandler = EventErrorHandler { failure ->
          failureSeen.complete(failure.cause.message.orEmpty())
        },
      ),
    ) {
      if (it.payload.value == 1) error("handler failure")
      received.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId)

    bus.publish(topic, Signal(1), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals("handler failure", withTimeout(2_000) { failureSeen.await() })
    bus.publish(topic, Signal(2), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(2, withTimeout(2_000) { received.await() })

    handle.cancelAndJoin()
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
        CoroutineExceptionHandler { _, failure -> reportedFailure.complete(failure) },
    )
    val healthyEvent = CompletableDeferred<Int>()

    val failedHandle = bus.subscribeIn(topic, scopeId, parent) {
      error("subscriber failure")
    }
    val healthyHandle = bus.subscribeIn(topic, scopeId, parent) {
      healthyEvent.complete(it.payload.value)
    }
    awaitSubscribers(bus, topic, scopeId, expected = 2)

    bus.publish(topic, Signal(10), EventMetadata(source = "test", scopeId = scopeId))
    assertEquals(10, withTimeout(2_000) { healthyEvent.await() })
    assertEquals("subscriber failure", withTimeout(2_000) { reportedFailure.await() }.message)
    awaitSubscribers(bus, topic, scopeId, expected = 1)
    assertTrue(parent.coroutineContext[Job]?.isActive == true)

    failedHandle.join()
    healthyHandle.cancelAndJoin()
    parent.cancel()
    bus.close()
  }

  @Test
  fun parentCancellationStopsSubscriptionAndReleasesPartition() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<Signal>("subscription.parent-cancel")
    val scopeId = ScopeId("project:parent-cancel")
    val parentJob = SupervisorJob()
    val parent = CoroutineScope(parentJob + Dispatchers.Default)

    val handle = bus.subscribeIn(topic, scopeId, parent) {
      kotlinx.coroutines.awaitCancellation()
    }
    awaitSubscribers(bus, topic, scopeId)
    parentJob.cancel()

    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) != 0) yield()
      handle.join()
    }
    assertTrue(parentJob.isCancelled)
    assertTrue(handle.isCompleted)
    withTimeout(2_000) {
      while (bus.activeUpstreamCount != 0) yield()
    }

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

  private suspend fun awaitNoSubscribers(
    bus: InMemoryEventBus,
    topic: EventTopic<Signal>,
    scopeId: ScopeId,
  ) {
    withTimeout(2_000) {
      while (bus.subscriberCount(topic, scopeId) != 0) yield()
    }
  }
}
