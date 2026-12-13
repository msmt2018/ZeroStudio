package com.zerostudio.idea.flow.event.android.util

import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.zerostudio.idea.flow.event.android.lifecycle.LifecycleSubscription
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
 * The Activity lifecycle bounds collection. The returned handle may be closed early by the
 * caller; durable work must use an application/service-owned scope instead.
 */
public fun <T : Event> EventSubscriber.subscribeWhileActivityAtLeast(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  activity: ComponentActivity,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription = subscribeWhileAtLeast(
  topic = topic,
  scopeId = scopeId,
  lifecycle = activity.lifecycle,
  ownerScope = activity.lifecycleScope,
  minActiveState = minActiveState,
  options = options,
  handler = handler,
)
