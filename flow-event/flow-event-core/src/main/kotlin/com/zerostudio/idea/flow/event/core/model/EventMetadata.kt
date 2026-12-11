package com.zerostudio.idea.flow.event.core.model

import java.time.Instant

/** Immutable event provenance. Sequence is assigned by the owning topic/scope partition. */
public data class EventMetadata(
  val eventId: EventId = EventId.random(),
  val correlationId: CorrelationId? = null,
  val causationId: CausationId? = null,
  val source: String,
  val scopeId: ScopeId,
  val occurredAt: Instant = Instant.now(),
  val sequence: EventSequence? = null,
  val schemaVersion: Int = 1,
) {
  init {
    require(source.isNotBlank()) { "source must not be blank" }
    require(schemaVersion > 0) { "schemaVersion must be positive" }
  }
}
