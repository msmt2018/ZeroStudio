package com.zerostudio.idea.flow.event.android.util

import androidx.fragment.app.Fragment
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
 * Subscribes while the Fragment's own lifecycle is at least [minActiveState].
 *
 * Use the Fragment lifecycle for Fragment-owned work and
 * viewLifecycleOwner.lifecycle for subscriptions that touch view instances. This extension
 * intentionally does not bind to the view lifecycle implicitly.
 */
public fun <T : Event> EventSubscriber.subscribeWhileFragmentAtLeast(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  fragment: Fragment,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription = subscribeWhileAtLeast(
  topic = topic,
  scopeId = scopeId,
  lifecycle = fragment.lifecycle,
  ownerScope = fragment.lifecycleScope,
  minActiveState = minActiveState,
  options = options,
  handler = handler,
)

/**
 * Subscribes while the Fragment's view lifecycle is at least [minActiveState].
 *
 * Call only after onViewCreated, while viewLifecycleOwner is available. This is the preferred
 * variant for handlers that access views or view-bound state.
 */
public fun <T : Event> EventSubscriber.subscribeWhileFragmentViewAtLeast(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  fragment: Fragment,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  options: SubscriptionOptions<T> = SubscriptionOptions(),
  handler: suspend (EventEnvelope<T>) -> Unit,
): LifecycleSubscription {
  val viewOwner = fragment.viewLifecycleOwner
  return subscribeWhileAtLeast(
    topic = topic,
    scopeId = scopeId,
    lifecycle = viewOwner.lifecycle,
    ownerScope = viewOwner.lifecycleScope,
    minActiveState = minActiveState,
    options = options,
    handler = handler,
  )
}
