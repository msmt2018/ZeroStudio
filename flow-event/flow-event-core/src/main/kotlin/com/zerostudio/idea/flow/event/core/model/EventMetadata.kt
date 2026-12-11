package com.zerostudio.idea.flow.event.core.model

import java.time.Instant

/** Immutable provenance metadata. Sequence is assigned by the owning partition, not globally. */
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
  /** Typed view of [source], retained as a derived value for source compatibility. */
  public val origin: EventOrigin
    get() = EventOrigin(source)

  /** Typed view of [schemaVersion], retained as a derived value for source compatibility. */
  public val version: EventVersion
    get() = EventVersion(schemaVersion)

  init {
    require(source.isNotBlank()) { "source must not be blank" }
    require(schemaVersion > 0) { "schemaVersion must be positive" }
  }
}
