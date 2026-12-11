package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Lifecycle handle for one Flow subscription.
 *
 * [close] requests cancellation without blocking. Use [cancelAndJoin] when the owner must wait
 * until upstream collection and its registration cleanup have completed.
 */
public interface SubscriptionHandle : AutoCloseable {
  public val isActive: Boolean

  public val isCompleted: Boolean

  /** Waits for natural completion, failure, or cancellation without changing its state. */
  public suspend fun join()

  /** Cancels this subscription and waits for its upstream cleanup to finish. */
  public suspend fun cancelAndJoin()

  /** Idempotently requests cancellation of this subscription only. */
  override fun close()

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
 * Collects a topic in [ownerScope].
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
  onEvent: suspend (com.zerostudio.idea.flow.event.core.model.EventEnvelope<T>) -> Unit,
): SubscriptionHandle {
  val ownerJob = checkNotNull(ownerScope.coroutineContext[Job]) {
    "ownerScope must contain a Job so subscription cancellation remains structured"
  }
  val supervisor = SupervisorJob(ownerJob)
  val subscriptionScope = CoroutineScope(ownerScope.coroutineContext + supervisor)
  val job = subscriptionScope.launch {
    events(topic, scopeId).collect(onEvent)
  }
  job.invokeOnCompletion {
    // A completed subscription must not leave a supervisor attached to the owner indefinitely.
    supervisor.cancel()
  }
  return SubscriptionHandle.from(job)
}
