package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** Idempotent cancellation handle for a subscription launched in a caller-owned scope. */
public fun interface SubscriptionHandle : AutoCloseable {
  override fun close()

  public companion object {
    public fun from(job: Job): SubscriptionHandle = SubscriptionHandle { job.cancel() }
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
  val supervisor = SupervisorJob(ownerScope.coroutineContext[Job])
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
