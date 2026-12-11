package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscription
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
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
 * Collects a topic in [ownerScope] with the default subscription policy.
 *
 * Each handle owns a child [SupervisorJob], so an uncaught handler failure terminates that
 * subscription without cancelling the owner scope or sibling subscriptions. The owner's Job
 * still cancels the subscription, and closing the handle cancels only its collection.
 *
 * The failure is reported through the [kotlinx.coroutines.CoroutineExceptionHandler] inherited
 * from [ownerScope]. Cancellation exceptions retain normal structured-concurrency semantics.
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

/**
 * Collects a topic with explicit filtering, failure and coroutine-start policies.
 *
 * A child [SupervisorJob] isolates this subscription from sibling subscriptions while retaining
 * cancellation from [ownerScope]. A missing owner Job is rejected rather than silently creating
 * an unstructured collection.
 */
public fun <T : Event> EventSubscriber.subscribeIn(
  topic: EventTopic<T>,
  scopeId: ScopeId,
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
    events(topic, scopeId).collect { envelope ->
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
