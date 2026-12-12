package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentDirtyTrackerTest {

  @Test
  fun commitMakesDocumentDirtyUntilExactRevisionIsSaved() {
    val tracker = DocumentDirtyTracker(DocumentVersion(10L))
    assertFalse(tracker.isDirty)

    tracker.onCommitted(DocumentVersion(11L))
    assertTrue(tracker.isDirty)

    assertEquals(
      DocumentDirtyTracker.SavepointResult.CURRENT_VERSION_SAVED,
      tracker.onSaveCompleted(DocumentVersion(11L)),
    )
    assertFalse(tracker.isDirty)
  }

  @Test
  fun lateSaveOfOlderSnapshotDoesNotMarkNewerRevisionClean() {
    val tracker = DocumentDirtyTracker(DocumentVersion(4L))
    tracker.onCommitted(DocumentVersion(5L))

    assertEquals(
      DocumentDirtyTracker.SavepointResult.OLDER_VERSION_SAVED_DOCUMENT_STILL_DIRTY,
      tracker.onSaveCompleted(DocumentVersion(4L)),
    )
    assertTrue(tracker.isDirty)

    assertEquals(
      DocumentDirtyTracker.SavepointResult.CURRENT_VERSION_SAVED,
      tracker.onSaveCompleted(DocumentVersion(5L)),
    )
    assertFalse(tracker.isDirty)
  }

  @Test
  fun staleOutOfOrderSaveDoesNotRegressSavepoint() {
    val tracker = DocumentDirtyTracker(DocumentVersion(2L))
    tracker.onCommitted(DocumentVersion(3L))
    tracker.onCommitted(DocumentVersion(4L))

    assertEquals(
      DocumentDirtyTracker.SavepointResult.CURRENT_VERSION_SAVED,
      tracker.onSaveCompleted(DocumentVersion(4L)),
    )
    assertEquals(
      DocumentDirtyTracker.SavepointResult.IGNORED_STALE_SAVE,
      tracker.onSaveCompleted(DocumentVersion(3L)),
    )
    assertEquals(DocumentVersion(4L), tracker.savepointVersion)
    assertFalse(tracker.isDirty)
  }

  @Test
  fun replacementResetsCurrentAndSavepointBaseline() {
    val tracker = DocumentDirtyTracker(DocumentVersion(0L))
    tracker.onCommitted(DocumentVersion(1L))
    tracker.invalidateSavepoint()
    assertTrue(tracker.isDirty)

    tracker.resetAfterReplacement(DocumentVersion(8L), initiallySaved = true)
    assertFalse(tracker.isDirty)
    assertEquals(DocumentVersion(8L), tracker.savepointVersion)
  }

  @Test(expected = IllegalArgumentException::class)
  fun commitMustAdvanceVersion() {
    DocumentDirtyTracker(DocumentVersion(2L)).onCommitted(DocumentVersion(2L))
  }

  @Test(expected = IllegalArgumentException::class)
  fun cannotSaveFutureVersion() {
    DocumentDirtyTracker(DocumentVersion(2L)).onSaveCompleted(DocumentVersion(3L))
  }
}
