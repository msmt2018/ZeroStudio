package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId

/** Generic typed publisher for Editor topics with an explicit document or instance scope. */
public class EditorEventPublisher(
  private val publisher: EventPublisher,
  private val source: String = DEFAULT_SOURCE,
) {
  init { require(source.isNotBlank()) { "Editor event source must not be blank" } }

  public suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    scopeId: ScopeId,
    correlationId: CorrelationId? = null,
  ): DeliveryResult =
    publisher.publish(topic, event, metadata(topic, scopeId, correlationId))

  public fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    scopeId: ScopeId,
    correlationId: CorrelationId? = null,
  ): DeliveryResult =
    publisher.tryPublish(topic, event, metadata(topic, scopeId, correlationId))

  private fun <T : Event> metadata(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    correlationId: CorrelationId?,
  ): EventMetadata =
    EventMetadata(
      correlationId = correlationId,
      source = source,
      scopeId = scopeId,
      schemaVersion = topic.schemaVersion,
    )

  public companion object {
    public const val DEFAULT_SOURCE: String = "flow-event-editor"
  }
}
