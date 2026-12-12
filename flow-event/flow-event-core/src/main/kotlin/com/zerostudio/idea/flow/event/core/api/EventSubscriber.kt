package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow

public interface EventSubscriber {
  /**
   * Returns a cold flow. A stream registration exists only while it is being collected and is
   * released when collection completes or is cancelled.
   *
   * Every active collector in the same topic/scope receives the same broadcast. Collectors in
   * different scopes are isolated. The stream uses one shared bounded buffer, not a private
   * queue per collector.
   */
  public fun <T : Event> events(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): Flow<EventEnvelope<T>>
}
