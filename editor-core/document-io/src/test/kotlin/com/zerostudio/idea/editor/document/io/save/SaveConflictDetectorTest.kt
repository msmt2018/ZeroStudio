package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class SaveConflictDetectorTest {
  @Test fun detectsChangedProviderRevisionWithoutConfusingDocumentVersion() {
    val detector = SaveConflictDetector()
    val checkpoint = SaveVersionCheckpoint(
      com.zerostudio.idea.editor.api.model.DocumentVersion(8),
      "revision-a",
      "memory:doc",
    )
    assertFalse(detector.hasConflict(checkpoint, DocumentResourceMetadata(URI("memory:doc"), providerRevision = "revision-a")))
    assertTrue(detector.hasConflict(checkpoint, DocumentResourceMetadata(URI("memory:doc"), providerRevision = "revision-b")))
  }
}