package com.zerostudio.idea.flow.event.core.model

import java.time.Instant

/**
 * Immutable provenance and causality metadata for one event occurrence.
 *
 * Event time ([occurredAt]) is wall-clock time. Elapsed time and deadlines must use
 * [com.zerostudio.idea.flow.event.core.util.MonotonicClock]. [sequence] is assigned by the
 * receiving bus partition and is independent from [eventId], [eventVersion], and schemaVersion.
 */
public data class EventMetadata(
  val eventId: EventId = EventId.random(),
  val correlationId: CorrelationId? = null,
  val causationId: CausationId? = null,
  val source: String,
  val scopeId: ScopeId,
  val occurredAt: Instant = Instant.now(),
  val sequence: EventSequence? = null,
  val schemaVersion: Int = 1,
  val eventVersion: EventVersion? = null,
) {
  /** Typed, validated view of the non-sensitive source identifier. */
  public val origin: EventOrigin
    get() = EventOrigin(source)


  init {
    EventOrigin(source)
    require(schemaVersion > 0) { "schemaVersion must be positive" }
  }
  public companion object {
    /** Creates metadata from a validated typed origin without a JVM constructor signature clash. */
    @JvmStatic
    @JvmOverloads
    public fun fromOrigin(
      origin: EventOrigin,
      scopeId: ScopeId,
      eventId: EventId = EventId.random(),
      correlationId: CorrelationId? = null,
      causationId: CausationId? = null,
      occurredAt: Instant = Instant.now(),
      sequence: EventSequence? = null,
      schemaVersion: Int = 1,
      eventVersion: EventVersion? = null,
    ): EventMetadata = EventMetadata(
      eventId = eventId,
      correlationId = correlationId,
      causationId = causationId,
      source = origin.value,
      scopeId = scopeId,
      occurredAt = occurredAt,
      sequence = sequence,
      schemaVersion = schemaVersion,
      eventVersion = eventVersion,
    )
  }

}
