package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.coroutineScope

/** Owns a hierarchy-aware scoped subscription for the active lifecycle intervals. */
public fun <T : Event> ScopedEventBus.subscribeWithLifecycle(
  topic: EventTopic<T>,
  subscriptionScope: EventScope,
  lifecycleOwner: LifecycleOwner,
  mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription {
  val eventBus = this
  return LifecycleEventCollector(lifecycleOwner, minActiveState).collect {
    coroutineScope {
      val handle = eventBus.subscribeIn(
        topic = topic,
        subscriptionScope = subscriptionScope,
        mode = mode,
        ownerScope = this,
        options = options,
        onEvent = onEvent,
      )
      handle.join()
    }
  }
}
