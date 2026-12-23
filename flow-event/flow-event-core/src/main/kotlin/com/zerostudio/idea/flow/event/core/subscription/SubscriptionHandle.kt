package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventSubscription
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin

/**
 * Backwards-compatible lifecycle handle for a managed event collection.
 *
 * [EventSubscription] is the API-level lifecycle contract. This subtype remains in the
 * subscription package and is returned by both bus-level and managed Flow subscriptions.
 */
public interface SubscriptionHandle : EventSubscription {
  public companion object {
    public fun from(job: Job): SubscriptionHandle = JobSubscriptionHandle(job)
  }
}

/**
 * Optional completion notification capability for handles backed by a coroutine Job.
 *
 * The returned disposable unregisters the callback. Implementations must preserve the
 * underlying Job completion semantics and may invoke the callback synchronously when already
 * complete.
 */
public interface CompletionAwareSubscriptionHandle : SubscriptionHandle {
  override fun invokeOnCompletion(
    handler: (cause: Throwable?) -> Unit,
  ): kotlinx.coroutines.DisposableHandle
}

private class JobSubscriptionHandle(
  private val job: Job,
) : CompletionAwareSubscriptionHandle {
  override fun start(): Boolean = job.start()

  override val isActive: Boolean
    get() = job.isActive

  override val isCompleted: Boolean
    get() = job.isCompleted

  override suspend fun join() {
    job.join()
  }

  override suspend fun cancelAndJoin() {
    job.cancelAndJoin()
  }

  override fun close() {
    job.cancel()
  }

  override fun invokeOnCompletion(
    handler: (cause: Throwable?) -> Unit,
  ): kotlinx.coroutines.DisposableHandle = job.invokeOnCompletion(handler = handler)
}

/** Collects a topic with the default exact-scope subscription policy. */
public fun <T : Event> EventSubscriber.subscribeIn(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  ownerScope: CoroutineScope,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle = subscribeIn(
  topic = topic,
  scopeId = scopeId,
  ownerScope = ownerScope,
  options = SubscriptionOptions(),
  onEvent = onEvent,
)

/** Collects a topic with explicit filtering, failure and coroutine-start policies. */
public fun <T : Event> EventSubscriber.subscribeIn(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  ownerScope: CoroutineScope,
  options: SubscriptionOptions<T>,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle = events(topic, scopeId).subscribeIn(ownerScope, options, onEvent)

/** Collects events from a scope using exact matching by default. */
public fun <T : Event> ScopedEventBus.subscribeIn(
  topic: EventTopic<T>,
  subscriptionScope: EventScope,
  ownerScope: CoroutineScope,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle = subscribeIn(
  topic = topic,
  subscriptionScope = subscriptionScope,
  mode = EventScopeMatcher.Mode.EXACT,
  ownerScope = ownerScope,
  options = SubscriptionOptions(),
  onEvent = onEvent,
)

/** Managed hierarchical subscription with explicit delivery and failure policies. */
public fun <T : Event> ScopedEventBus.subscribeIn(
  topic: EventTopic<T>,
  subscriptionScope: EventScope,
  mode: EventScopeMatcher.Mode,
  ownerScope: CoroutineScope,
  options: SubscriptionOptions<T>,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle =
  eventsScoped(topic, subscriptionScope, mode).subscribeIn(ownerScope, options, onEvent)
