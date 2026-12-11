package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventEnvelope
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventSubscription
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.EventEnvelope as ModelEventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Backwards-compatible lifecycle handle for a managed event collection.
 *
 * [EventSubscription] is the API-level lifecycle contract. This subtype remains in the
 * subscription package because it is returned by [EventSubscriber.subscribeIn].
 */
public interface SubscriptionHandle : EventSubscription {
  public companion object {
    public fun from(job: Job): SubscriptionHandle = JobSubscriptionHandle(job)
  }
}

private class JobSubscriptionHandle(
  private val job: Job,
) : SubscriptionHandle {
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
}

/**
 * Collects a topic in [ownerScope] with the default exact-scope subscription policy.
 *
 * Each handle owns a child [SupervisorJob], so an uncaught handler failure terminates that
 * subscription without cancelling the owner scope or sibling subscriptions. The owner's Job
 * still cancels the subscription, and closing the handle cancels only its collection.
 */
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
): SubscriptionHandle = launchManagedSubscription(
  ownerScope = ownerScope,
  options = options,
  upstream = events(topic, scopeId),
  onEvent = onEvent,
)

/**
 * Collects events from [subscriptionScope] and its descendants when [mode] requests it.
 *
 * The scope topology is captured by the immutable [EventScope] supplied at registration time.
 * The returned handle owns only this collection and is cancelled with [ownerScope].
 */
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
): SubscriptionHandle = launchManagedSubscription(
  ownerScope = ownerScope,
  options = options,
  upstream = eventsScoped(topic, subscriptionScope, mode),
  onEvent = onEvent,
)

private fun <T : Event> launchManagedSubscription(
  ownerScope: CoroutineScope,
  options: SubscriptionOptions<T>,
  upstream: Flow<ModelEventEnvelope<T>>,
  onEvent: suspend (ModelEventEnvelope<T>) -> Unit,
): SubscriptionHandle {
  val ownerJob = checkNotNull(ownerScope.coroutineContext[Job]) {
    "ownerScope must contain a Job so subscription cancellation remains structured"
  }
  val supervisor = SupervisorJob(ownerJob)
  val subscriptionScope = CoroutineScope(ownerScope.coroutineContext + supervisor)
  val job = subscriptionScope.launch(start = options.start) {
    upstream.collect { envelope ->
      try {
        if (options.filter(envelope)) onEvent(envelope)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        try {
          options.onFailure(envelope, failure)
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (handlerFailure: Exception) {
          if (handlerFailure !== failure) handlerFailure.addSuppressed(failure)
          throw handlerFailure
        }

        if (options.failurePolicy == SubscriptionFailurePolicy.CANCEL) {
          throw failure
        }
      }
    }
  }
  job.invokeOnCompletion {
    // A completed subscription must not leave a supervisor attached to the owner indefinitely.
    supervisor.cancel()
  }
  return SubscriptionHandle.from(job)
}
