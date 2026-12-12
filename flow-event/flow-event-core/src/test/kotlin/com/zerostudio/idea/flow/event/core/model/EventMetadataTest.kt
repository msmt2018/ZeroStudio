package com.zerostudio.idea.flow.event.core.model

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import org.junit.Assert.assertEquals
import org.junit.Test

class EventMetadataTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun exposesTypedOriginWithoutChangingMetadataConstructor() {
    val metadata = EventMetadata(
      source = "editor.document",
      scopeId = ScopeId("document:42"),
      schemaVersion = 3,
    )

    assertEquals(EventOrigin("editor.document"), metadata.origin)
    assertEquals("editor.document", metadata.source)
    assertEquals(3, metadata.schemaVersion)
    assertEquals(3, EventTopic.of<Signal>("editor.signal", 3).schemaVersion)
  }

}
