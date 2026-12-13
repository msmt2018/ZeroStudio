package com.zerostudio.idea.flow.event.android.util

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import com.zerostudio.idea.flow.event.android.LifecycleSubscription
import com.zerostudio.idea.flow.event.android.subscribeWhileAtLeast
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions

/**
 * Subscribes to a topic while a [ComponentActivity] is at least [minActiveState].
 *
 * The returned handle must be closed when the caller no longer needs the subscription. The
 * Activity lifecycle still bounds the active collection and automatically stops it at DESTROYED.
 */
public fun <T : Event> EventSubscriber.subscribeWhileActivityAtLeast(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  activity: ComponentActivity,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription = LifecycleSubscriptionAdapter.subscribe(
  subscriber = this,
  topic = topic,
  scopeId = scopeId,
  lifecycle = activity.lifecycle,
  ownerScope = activity.lifecycleScope,
  minActiveState = minActiveState,
  options = options,
  handler = handler,
)
