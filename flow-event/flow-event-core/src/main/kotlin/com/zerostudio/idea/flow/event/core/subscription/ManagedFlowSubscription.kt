package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.error.SubscriberFailure
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Collects a SharedFlow with a readiness callback that runs after the collector is registered.
 *
 * This overload is intended for hot SharedFlow/StateFlow sources where a producer must not emit
 * until the subscription is actually attached. For arbitrary cold Flow sources, use the regular
 * subscribeIn overload; collection start alone is not a general upstream-readiness guarantee.
 */
public fun <T : Event> SharedFlow<EventEnvelope<T>>.subscribeIn(
  ownerScope: CoroutineScope,
  options: SubscriptionOptions<T>,
  onSubscriptionReady: suspend () -> Unit,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle = onSubscription {
  onSubscriptionReady()
}.subscribeIn(ownerScope, options, onEvent)

/**
 * Collects this cold event flow as one structured subscription owned by [ownerScope].
 *
 * Compose multiple event flows with standard Flow operators before calling this function when
 * they share a lifecycle owner. That keeps one owner child Job and [SubscriptionHandle] for the
 * composed collection; any internal coroutines used by Flow operators remain structured under
 * that collection. Upstream ordering, buffering, and cancellation semantics are unchanged. The
 * owner scope must contain a [Job].
 */
public fun <T : Event> Flow<EventEnvelope<T>>.subscribeIn(
  ownerScope: CoroutineScope,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle = subscribeIn(
  ownerScope = ownerScope,
  options = SubscriptionOptions(),
  onEvent = onEvent,
)

/**
 * Collects this cold event flow with explicit filtering, failure, and coroutine-start policies.
 *
 * The callback runs sequentially in this subscription. Cancellation is always propagated;
 * ordinary callback and filter failures follow [SubscriptionOptions.failurePolicy].
 */
public fun <T : Event> Flow<EventEnvelope<T>>.subscribeIn(
  ownerScope: CoroutineScope,
  options: SubscriptionOptions<T>,
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): SubscriptionHandle {
  val ownerJob = checkNotNull(ownerScope.coroutineContext[Job]) {
    "ownerScope must contain a Job so subscription cancellation remains structured"
  }
  val supervisor = SupervisorJob(ownerJob)
  val subscriptionScope = CoroutineScope(ownerScope.coroutineContext + supervisor)
  val job = subscriptionScope.launch(start = options.start) {
    collect { envelope ->
      try {
        if (options.filter(envelope)) onEvent(envelope)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (failure: Exception) {
        try {
          options.onFailure(envelope, failure)
          options.errorHandler?.handle(SubscriberFailure.from(envelope, failure))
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
