package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Recreates and releases a domain subscription for each active lifecycle interval. */
public fun <T : Event> EventDomain.subscribeWithLifecycle(
  topic: EventTopic<T>,
  lifecycleOwner: LifecycleOwner,
  mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  onEvent: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription {
  val domain = this
  return LifecycleEventCollector(lifecycleOwner, minActiveState).collect {
    val handle = domain.subscribe(topic, mode, options, onEvent)
    try {
      handle.join()
    } finally {
      withContext(NonCancellable) { handle.cancelAndJoin() }
    }
  }
}
