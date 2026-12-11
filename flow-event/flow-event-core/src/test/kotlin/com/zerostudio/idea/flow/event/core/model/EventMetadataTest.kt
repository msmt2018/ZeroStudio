package com.zerostudio.idea.flow.event.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class EventMetadataTest {
  @Test
  fun exposesTypedOriginAndSchemaVersionWithoutChangingMetadataConstructor() {
    val metadata = EventMetadata(
      source = "editor.document",
      scopeId = ScopeId("document:42"),
      schemaVersion = 3,
    )

    assertEquals(EventOrigin("editor.document"), metadata.origin)
    assertEquals(EventVersion(3), metadata.version)
    assertEquals("editor.document", metadata.source)
    assertEquals(3, metadata.schemaVersion)
  }
}
