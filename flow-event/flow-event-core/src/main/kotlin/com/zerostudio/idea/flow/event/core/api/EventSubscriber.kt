package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow

public interface EventSubscriber {
  public fun <T : Event> events(topic: EventTopic<T>, scopeId: ScopeId): Flow<EventEnvelope<T>>
}
