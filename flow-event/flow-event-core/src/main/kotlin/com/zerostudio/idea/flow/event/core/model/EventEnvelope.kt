package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.api.Event

/** Couples an immutable event payload with its delivery provenance. */
public data class EventEnvelope<out T : Event>(
  val topicId: String,
  val metadata: EventMetadata,
  val payload: T,
) {
  init { require(topicId.isNotBlank()) { "topicId must not be blank" } }
}
