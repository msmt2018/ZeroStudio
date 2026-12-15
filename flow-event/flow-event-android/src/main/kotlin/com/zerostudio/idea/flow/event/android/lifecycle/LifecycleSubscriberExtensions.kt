package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.coroutineScope

/** Owns a scoped Core event subscription for the active lifecycle intervals. */
public fun <T : Event> EventSubscriber.subscribeWithLifecycle(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  lifecycleOwner: LifecycleOwner,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription {
  val subscriber = this
  return LifecycleEventCollector(lifecycleOwner, minActiveState).collect {
    coroutineScope {
      val handle = subscriber.subscribeIn(
        topic = topic,
        scopeId = scopeId,
        ownerScope = this,
        options = options,
        onEvent = onEvent,
      )
      handle.join()
    }
  }
}
