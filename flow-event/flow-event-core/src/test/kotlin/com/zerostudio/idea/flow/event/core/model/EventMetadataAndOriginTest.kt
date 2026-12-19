package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EventMetadataAndOriginTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun typedOriginConstructorPreservesSchemaAndDomainVersionIndependently() {
    val metadata = EventMetadata.fromOrigin(
      origin = EventOrigin("editor.document"),
      scopeId = ScopeId("document:42"),
      correlationId = CorrelationId("operation:compile"),
      causationId = CausationId("event:previous"),
      schemaVersion = 3,
      eventVersion = EventVersion(19),
    )

    assertEquals("editor.document", metadata.source)
    assertEquals(EventOrigin("editor.document"), metadata.origin)
    assertEquals(3, metadata.schemaVersion)
    assertEquals(EventVersion(19), metadata.eventVersion)
    assertEquals("operation:compile", metadata.correlationId?.value)
    assertEquals("event:previous", metadata.causationId?.value)
    assertEquals(3, EventTopic.of<Signal>("editor.signal", 3).schemaVersion)
  }

  @Test
  fun legacySourceConstructorRemainsAValidatedTypedOriginView() {
    val metadata = EventMetadata(
      source = "editor.document",
      scopeId = ScopeId("document:42"),
      schemaVersion = 3,
    )

    assertEquals(EventOrigin("editor.document"), metadata.origin)
    assertEquals("editor.document", metadata.source)
    assertEquals(3, metadata.schemaVersion)
    assertNull(metadata.eventVersion)
  }

  @Test(expected = IllegalArgumentException::class)
  fun correlationIdRejectsControlCharacters() {
    CorrelationId("operation\nsecret")
  }

  @Test(expected = IllegalArgumentException::class)
  fun causationIdRejectsOverlongValues() {
    CausationId("x".repeat(257))
  }

  @Test(expected = IllegalArgumentException::class)
  fun scopeIdRejectsControlCharacters() {
    ScopeId("workspace\u0000id")
  }
}
