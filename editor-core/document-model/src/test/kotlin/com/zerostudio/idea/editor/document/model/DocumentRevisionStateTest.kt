package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentRevisionStateTest {
  private fun initial() = DocumentRevisionState(
    documentId = DocumentId("revision-test"),
    version = DocumentVersion(0L),
  )

  @Test
  fun commitAndExactVersionSavePreserveDirtyStateDuringConcurrentEdits() {
    val edited = initial().committed(DocumentVersion(1L))
    assertTrue(edited.isDirty)

    val newerEdit = edited.committed(DocumentVersion(2L))
    val savedOlderSnapshot = newerEdit.markSaved(DocumentVersion(1L))
    assertTrue(savedOlderSnapshot.isDirty)
    assertEquals(DocumentVersion(1L), savedOlderSnapshot.savedVersion)

    val savedCurrentSnapshot = savedOlderSnapshot.markSaved(DocumentVersion(2L))
    assertFalse(savedCurrentSnapshot.isDirty)
    assertEquals(DocumentVersion(2L), savedCurrentSnapshot.savedVersion)
  }

  @Test
  fun lateOlderSaveCompletionCannotMoveSavepointBackwards() {
    val state = initial()
      .committed(DocumentVersion(1L))
      .committed(DocumentVersion(2L))
      .markSaved(DocumentVersion(2L))

    val lateCompletion = state.markSaved(DocumentVersion(1L))
    assertEquals(DocumentVersion(2L), lateCompletion.savedVersion)
    assertTrue(lateCompletion.isDirty)
  }

  @Test
  fun ignoresDuplicateAndOutOfOrderExternalObservations() {
    val observed = initial().observeExternalChange(4L)
    assertTrue(observed.hasExternalChanges)
    assertSame(observed, observed.observeExternalChange(4L))
    assertSame(observed, observed.observeExternalChange(3L))

    val newer = observed.observeExternalChange(5L)
    assertEquals(5L, newer.externalRevision)
    assertTrue(newer.hasExternalChanges)
  }

  @Test
  fun staleAcknowledgementCannotClearNewerExternalChange() {
    val state = initial().observeExternalChange(4L).observeExternalChange(5L)
    val unchanged = state.acknowledgeExternalChange(4L)
    assertSame(state, unchanged)
    assertTrue(unchanged.hasExternalChanges)

    val acknowledged = state.acknowledgeExternalChange(5L)
    assertFalse(acknowledged.hasExternalChanges)
  }

  @Test
  fun reloadAdvancesLogicalVersionAndClearsExternalDirtyState() {
    val state = initial()
      .committed(DocumentVersion(1L))
      .observeExternalChange(9L)
    val reloaded = state.reloaded(DocumentVersion(2L), 9L)

    assertEquals(DocumentVersion(2L), reloaded.version)
    assertEquals(DocumentVersion(2L), reloaded.savedVersion)
    assertFalse(reloaded.isDirty)
    assertFalse(reloaded.hasExternalChanges)
    assertEquals(state.generation + 1L, reloaded.generation)
  }

  @Test
  fun rejectsNonMonotonicCommitsAndStaleReloads() {
    val state = initial().committed(DocumentVersion(1L))
    assertThrows(IllegalArgumentException::class.java) {
      state.committed(DocumentVersion(1L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      state.reloaded(DocumentVersion(2L), 0L)
    }
  }
}
