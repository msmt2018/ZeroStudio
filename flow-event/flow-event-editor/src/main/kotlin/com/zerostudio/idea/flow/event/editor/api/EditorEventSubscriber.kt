package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/** Generic typed subscriber for document- and editor-instance-scoped Editor topics. */
public class EditorEventSubscriber(
  private val subscriber: EventSubscriber,
) {
  public fun <T : Event> events(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): Flow<EventEnvelope<T>> = subscriber.events(topic, scopeId)

  public fun <T : Event> subscribeIn(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    ownerScope: CoroutineScope,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
    onEvent: suspend (EventEnvelope<T>) -> Unit,
  ): SubscriptionHandle =
    events(topic, scopeId).subscribeIn(
      ownerScope = ownerScope,
      options = options,
      onEvent = onEvent,
    )
}
