package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.util.WallClock

/**
 * Creates event metadata with injectable identity and wall-clock sources.
 *
 * The factory is stateless apart from its injected providers and is safe to share when those
 * providers are thread-safe. It does not assign partition sequence numbers; the bus owns them.
 */
public class EventMetadataFactory(
  private val eventIdGenerator: EventIdGenerator = EventIdGenerator.RANDOM_UUID,
  private val wallClock: WallClock = WallClock.SYSTEM,
) {
  public fun create(
    topic: EventTopic<*>,
    scopeId: ScopeId,
    source: String,
    correlationId: CorrelationId? = null,
    causationId: CausationId? = null,
    eventVersion: EventVersion? = null,
  ): EventMetadata = EventMetadata(
    eventId = eventIdGenerator.nextId(),
    correlationId = correlationId,
    causationId = causationId,
    source = source,
    scopeId = scopeId,
    occurredAt = wallClock.now(),
    schemaVersion = topic.schemaVersion,
    eventVersion = eventVersion,
  )

  /** Creates metadata for a causally derived event, inheriting the parent's correlation. */
  public fun deriveFrom(
    topic: EventTopic<*>,
    scopeId: ScopeId,
    source: String,
    parent: EventEnvelope<*>,
    eventVersion: EventVersion? = null,
  ): EventMetadata = create(
    topic = topic,
    scopeId = scopeId,
    source = source,
    correlationId = parent.metadata.correlationId ?: CorrelationId(parent.metadata.eventId.value),
    causationId = CausationId(parent.metadata.eventId.value),
    eventVersion = eventVersion,
  )
}

/** Derives provenance metadata for an event causally produced from this envelope. */
public fun EventEnvelope<*>.deriveMetadata(
  factory: EventMetadataFactory,
  topic: EventTopic<*>,
  scopeId: ScopeId = metadata.scopeId,
  source: String,
  eventVersion: EventVersion? = null,
): EventMetadata = factory.deriveFrom(topic, scopeId, source, this, eventVersion)
