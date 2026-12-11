package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata

/** Runtime validation at erased Java/generic boundaries and internal stream boundaries. */
public object EventValidation {
  /** Rejects raw/unchecked calls that pair a topic with a payload of another event class. */
  public fun <T : Event> validatePayload(topic: EventTopic<T>, payload: T?) {
    val payloadType = payload?.javaClass?.name ?: "null"
    require(payload != null && topic.eventClass.isInstance(payload)) {
      "Payload type $payloadType does not match topic '${topic.id}' " +
        "(${topic.eventClass.name})"
    }
  }

  /** Ensures caller metadata identifies the schema declared by the topic. */
  public fun <T : Event> validateMetadata(topic: EventTopic<T>, metadata: EventMetadata) {
    require(metadata.schemaVersion == topic.schemaVersion) {
      "Metadata schema version ${metadata.schemaVersion} does not match topic '${topic.id}' " +
        "version ${topic.schemaVersion}"
    }
  }

  /** Validates topic identity, schema version and payload before an envelope enters a consumer. */
  public fun <T : Event> validateEnvelope(topic: EventTopic<T>, envelope: EventEnvelope<T>) {
    require(envelope.topicId == topic.id) {
      "Envelope topic '${envelope.topicId}' does not match requested topic '${topic.id}'"
    }
    validateMetadata(topic, envelope.metadata)
    validatePayload(topic, envelope.payload)
  }
}
