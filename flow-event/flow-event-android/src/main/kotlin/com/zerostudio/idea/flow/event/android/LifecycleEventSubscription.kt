package com.zerostudio.idea.flow.event.android

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import com.zerostudio.idea.flow.event.android.lifecycle.LifecycleSubscription
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Collects a Flow Event topic only while [lifecycle] is at least [minActiveState].
 *
 * Each active lifecycle interval receives a fresh managed SubscriptionHandle. When the host
 * drops below the requested state, collection is cancelled and the handle is joined before
 * resources are released. The supplied [ownerScope] remains caller-owned.
 *
 * This adapter does not create a bus, alter delivery semantics, or retain UI objects in event
 * payloads. Publishers and subscribers continue to use the shared Flow Event core.
 */
public fun <T : Event> EventSubscriber.subscribeWhileAtLeast(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  lifecycle: Lifecycle,
  ownerScope: CoroutineScope,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription {
  require(minActiveState != Lifecycle.State.DESTROYED) {
    "DESTROYED is not a valid minimum active state"
  }

  val subscriber = this
  val job = ownerScope.launch {
    lifecycle.repeatOnLifecycle(minActiveState) {
      val subscription: SubscriptionHandle =
        subscriber.subscribeIn(topic, scopeId, this, options, handler)
      try {
        awaitCancellation()
      } finally {
        withContext(NonCancellable) {
          subscription.cancelAndJoin()
        }
      }
    }
  }
  return LifecycleSubscription(job)
}
