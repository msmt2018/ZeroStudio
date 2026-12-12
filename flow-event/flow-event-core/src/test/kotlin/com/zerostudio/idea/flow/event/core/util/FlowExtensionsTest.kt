package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class FlowExtensionsTest {
  private data class Signal(val value: Int) : Event
  private data class OtherSignal(val value: String) : Event

  @Test
  fun envelopeOperatorsPreserveIdentityAndApplyPayloadAndScopeFilters() = runBlocking {
    val topic = EventTopic.of<Signal>("test.flow-extensions")
    val requestedScope = ScopeId("project:requested")
    val otherScope = ScopeId("project:other")
    val envelopes = flowOf(
      envelope(topic, requestedScope, 1),
      envelope(topic, otherScope, 2),
      envelope(topic, requestedScope, 3),
    )
    val observed = ArrayList<Int>()

    val payloads = envelopes
      .validateFor(topic)
      .filterScope(requestedScope)
      .filterPayload { it.value > 1 }
      .onEachPayload { observed += it.value }
      .mapPayload()
      .toList()

    assertEquals(listOf(3), payloads.map { it.value })
    assertEquals(listOf(3), observed)
  }

  @Test
  fun validateForRejectsTopicAndSchemaMismatchesInsteadOfDroppingThem() = runBlocking {
    val expected = EventTopic.of<Signal>("test.expected", schemaVersion = 2)
    val wrongTopic = EventTopic.of<Signal>("test.other", schemaVersion = 2)
    val scope = ScopeId("project:validation")

    val topicFailure = assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        flowOf(envelope(wrongTopic, scope, 1)).validateFor(expected).first()
      }
    }
    assertEquals(true, topicFailure.message.orEmpty().contains("does not match expected topic"))

    val schemaFailure = assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        flowOf(envelope(EventTopic.of<Signal>("test.expected"), scope, 2))
          .validateFor(expected)
          .first()
      }
    }
    assertEquals(true, schemaFailure.message.orEmpty().contains("schemaVersion"))
  }

  @Test
  fun validationAcceptsMatchingTopicAndMetadataSchema() {
    val topic = EventTopic.of<Signal>("test.valid", schemaVersion = 3)
    val scope = ScopeId("project:valid")
    val event = Signal(9)
    val metadata = EventMetadata(source = "test", scopeId = scope, schemaVersion = 3)

    EventValidation.validate(topic, event, metadata)
    EventValidation.validateEnvelope(
      topic,
      EventEnvelope(topic.id, metadata, event),
    )
  }

  @Test
  fun validationRejectsRuntimePayloadClassMismatchAcrossErasedGenericBoundary() {
    val signalTopic = EventTopic.of<Signal>("test.runtime-payload")
    @Suppress("UNCHECKED_CAST")
    val erasedTopic = signalTopic as EventTopic<Event>
    val metadata = EventMetadata(
      source = "flow-event-core-test",
      scopeId = ScopeId("project:runtime-payload"),
    )

    val failure = assertThrows(IllegalArgumentException::class.java) {
      EventValidation.validate(erasedTopic, OtherSignal("wrong payload"), metadata)
    }

    assertEquals(true, failure.message.orEmpty().contains("does not match topic"))
  }

  private fun envelope(
    topic: EventTopic<Signal>,
    scope: ScopeId,
    value: Int,
  ): EventEnvelope<Signal> = EventEnvelope(
    topicId = topic.id,
    metadata = EventMetadata(
      source = "flow-event-core-test",
      scopeId = scope,
      schemaVersion = topic.schemaVersion,
    ),
    payload = Signal(value),
  )
}
