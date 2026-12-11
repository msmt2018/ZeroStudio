package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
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
 * Collects a topic in [ownerScope]. Closing the returned handle cancels only this collection;
 * it does not cancel [ownerScope] or sibling subscriptions.
 */
public fun <T : Event> EventSubscriber.subscribeIn(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  ownerScope: CoroutineScope,
  onEvent: suspend (com.zerostudio.idea.flow.event.core.model.EventEnvelope<T>) -> Unit,
): SubscriptionHandle {
  val job = ownerScope.launch {
    events(topic, scopeId).collect(onEvent)
  }
  return SubscriptionHandle.from(job)
}
