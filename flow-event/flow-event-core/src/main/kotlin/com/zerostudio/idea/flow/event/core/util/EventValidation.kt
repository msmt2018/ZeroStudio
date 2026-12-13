package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata

/**
 * Central validation for the identity and schema boundary of typed event delivery.
 *
 * Validation is deliberately deterministic and allocation-light: it checks the topic identity,
 * runtime payload class, and schemaVersion without serializing or inspecting arbitrary payload
 * fields. Domain-specific invariants belong to the event type or its owning domain.
 */
public object EventValidation {
  /** Validates a payload against the topic's declared runtime event class. */
  public fun <T : Event> validatePayload(
    topic: EventTopic<T>,
    event: T?,
  ) {
    require(topic.id.isNotBlank()) { "Topic id must not be blank" }
    require(topic.schemaVersion > 0) { "Topic schemaVersion must be positive" }
    require(event != null) { "Event payload must not be null for topic '${topic.id}'" }
    require(topic.eventClass.isInstance(event)) {
      "Payload class ${event.javaClass.name} does not match topic '${topic.id}' " +
        "event class ${topic.eventClass.name}"
    }
  }

  /** Validates metadata schema compatibility with the topic contract. */
  public fun <T : Event> validateMetadata(
    topic: EventTopic<T>,
    metadata: EventMetadata,
  ) {
    require(topic.id.isNotBlank()) { "Topic id must not be blank" }
    require(topic.schemaVersion > 0) { "Topic schemaVersion must be positive" }
    require(metadata.schemaVersion == topic.schemaVersion) {
      "metadata schemaVersion ${metadata.schemaVersion} does not match topic '${topic.id}' " +
        "schemaVersion ${topic.schemaVersion} (schema version mismatch)"
    }
  }

  /**
   * Validates an event before it is admitted to a topic.
   *
   * The runtime class check protects Java callers and erased/raw generic boundaries where Kotlin's
   * compile-time [T] constraint is not sufficient. Metadata schema must match the topic contract.
   *
   * @throws IllegalArgumentException when the payload or metadata violates the topic contract.
   */
  public fun <T : Event> validate(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ) {
    validatePayload(topic, event)
    validateMetadata(topic, metadata)
  }

  /**
   * Validates an envelope received from a stream against the expected topic contract.
   *
   * In addition to [validate], the envelope's topic identity must match exactly. Scope matching
   * remains the responsibility of the subscription/router because hierarchical subscriptions may
   * intentionally receive envelopes from descendant scopes.
   *
   * @throws IllegalArgumentException when the envelope belongs to another topic or schema.
   */
  public fun <T : Event> validateEnvelope(
    topic: EventTopic<T>,
    envelope: EventEnvelope<T>,
  ) {
    require(envelope.topicId == topic.id) {
      "Envelope topic '${envelope.topicId}' does not match expected topic '${topic.id}'"
    }
    validate(topic, envelope.payload, envelope.metadata)
  }
}
