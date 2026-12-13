package com.zerostudio.idea.flow.event.android.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId

/**
 * Collects one typed event topic as a composition-scoped effect.
 *
 * Collection is lifecycle-aware and is cancelled when the composable leaves composition. The
 * subscription is cold and owned by this effect; this does not create or retain an EventHub.
 */
@Composable
public fun <T : Event> EventSubscriber.EventEffect(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  onEvent: (EventEnvelope<T>) -> Unit,
) {
  val eventFlow = remember(this, topic, scopeId) { events(topic, scopeId) }
  eventFlow.CollectEventWithLifecycle(
    lifecycleOwner = lifecycleOwner,
    minActiveState = minActiveState,
    onEvent = onEvent,
  )
}
