package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import org.junit.Assert.assertTrue
import org.junit.Test

class EventValidationTest {
  private data class Signal(val value: Int) : Event
  private data class OtherSignal(val value: String) : Event

  @Test
  fun acceptsMatchingTopicAndPayload() {
    val topic = EventTopic.of<Signal>("validation.signal")
    EventValidation.validatePayload(topic, Signal(1))
    EventValidation.validateEnvelope(
      topic,
      EventEnvelope(topic.id, EventMetadata(source = "test", scopeId = ScopeId("scope")), Signal(1)),
    )
  }

  @Test
  fun rejectsPayloadThatDoesNotMatchRuntimeTopicClass() {
    @Suppress("UNCHECKED_CAST")
    val topic = EventTopic("validation.mismatch", OtherSignal::class.java as Class<Signal>)

    try {
      EventValidation.validatePayload(topic, Signal(1))
      throw AssertionError("Expected mismatched payload to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains(topic.id))
    }
  }

  @Test
  fun rejectsMetadataWithDifferentTopicSchemaVersion() {
    val topic = EventTopic("validation.version", Signal::class.java, schemaVersion = 2)
    val metadata = EventMetadata(source = "test", scopeId = ScopeId("scope"), schemaVersion = 1)

    try {
      EventValidation.validateMetadata(topic, metadata)
      throw AssertionError("Expected mismatched schema version to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("schema version mismatch"))
    }
  }

  @Test
  fun rejectsNullPayloadAtJavaInteropBoundary() {
    val topic = EventTopic.of<Signal>("validation.null")
    try {
      EventValidation.validatePayload(topic, null)
      throw AssertionError("Expected null payload to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("null"))
    }
  }

  @Test
  fun rejectsMetadataWithDifferentSchemaVersion() {
    val topic = EventTopic.of<Signal>("validation.schema", schemaVersion = 2)
    val metadata = EventMetadata(
      source = "test",
      scopeId = ScopeId("scope"),
      schemaVersion = 1,
    )

    try {
      EventValidation.validateMetadata(topic, metadata)
      throw AssertionError("Expected metadata schema mismatch to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("schema version mismatch"))
    }
  }

  @Test
  fun rejectsEnvelopeFromAnotherTopic() {
    val topic = EventTopic.of<Signal>("validation.expected")
    val envelope = EventEnvelope(
      "validation.actual",
      EventMetadata(source = "test", scopeId = ScopeId("scope")),
      Signal(1),
    )

    try {
      EventValidation.validateEnvelope(topic, envelope)
      throw AssertionError("Expected mismatched topic identity to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("does not match"))
    }
  }
}
