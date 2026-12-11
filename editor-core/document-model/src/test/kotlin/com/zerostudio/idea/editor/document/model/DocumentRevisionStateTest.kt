package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.HistoryPosition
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
    historyPosition = HistoryPosition(0L),
  )

  @Test
  fun commitAndExactVersionSavePreserveDirtyStateDuringConcurrentEdits() {
    val edited = initial().committed(DocumentVersion(1L), HistoryPosition(1L))
    assertTrue(edited.isDirty)

    val newerEdit = edited.committed(DocumentVersion(2L), HistoryPosition(2L))
    val savedOlderSnapshot = newerEdit.markSaved(DocumentVersion(1L), HistoryPosition(1L))
    assertTrue(savedOlderSnapshot.isDirty)
    assertEquals(HistoryPosition(1L), savedOlderSnapshot.savePointPosition)

    val savedCurrentSnapshot = savedOlderSnapshot.markSaved(
      DocumentVersion(2L),
      HistoryPosition(2L),
    )
    assertFalse(savedCurrentSnapshot.isDirty)
    assertEquals(DocumentVersion(2L), savedCurrentSnapshot.savedVersion)
  }

  @Test
  fun undoAndRedoUseHistoryIdentityRatherThanVersionEqualityForDirtyState() {
    val saved = initial()
      .committed(DocumentVersion(1L), HistoryPosition(1L))
      .committed(DocumentVersion(2L), HistoryPosition(2L))
      .markSaved(DocumentVersion(2L), HistoryPosition(2L))

    val undonePastSavePoint = saved.historyNavigated(
      DocumentVersion(3L),
      HistoryPosition(1L),
    )
    assertTrue(undonePastSavePoint.isDirty)

    val redoneToSavePoint = undonePastSavePoint.historyNavigated(
      DocumentVersion(4L),
      HistoryPosition(2L),
    )
    assertFalse(redoneToSavePoint.isDirty)
    assertEquals(DocumentVersion(4L), redoneToSavePoint.version)
  }

  @Test
  fun lateOlderSaveCompletionCannotMoveSavepointBackwards() {
    val dirty = initial()
      .committed(DocumentVersion(1L), HistoryPosition(1L))
      .committed(DocumentVersion(2L), HistoryPosition(2L))
      .markSaved(DocumentVersion(2L), HistoryPosition(2L))
      .committed(DocumentVersion(3L), HistoryPosition(3L))

    val lateCompletion = dirty.markSaved(DocumentVersion(1L), HistoryPosition(1L))
    assertEquals(HistoryPosition(2L), lateCompletion.savePointPosition)
    assertTrue(lateCompletion.isDirty)
  }

  @Test
  fun prunedSavedHistoryIdentityKeepsDocumentDirty() {
    val state = initial()
      .committed(DocumentVersion(1L), HistoryPosition(1L))
      .markSaved(DocumentVersion(1L), null)

    assertTrue(state.isDirty)
    assertEquals(null, state.savePointPosition)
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
  fun reloadAdvancesLogicalVersionAndResetsHistorySavePoint() {
    val state = initial()
      .committed(DocumentVersion(1L), HistoryPosition(1L))
      .observeExternalChange(9L)
    val reloaded = state.reloaded(
      newVersion = DocumentVersion(2L),
      newHistoryPosition = HistoryPosition(2L),
      sourceRevision = 9L,
    )

    assertEquals(DocumentVersion(2L), reloaded.version)
    assertEquals(HistoryPosition(2L), reloaded.savePointPosition)
    assertFalse(reloaded.isDirty)
    assertFalse(reloaded.hasExternalChanges)
    assertEquals(state.generation + 1L, reloaded.generation)
  }

  @Test
  fun rejectsNonMonotonicCommitsAndStaleReloads() {
    val state = initial().committed(DocumentVersion(1L), HistoryPosition(1L))
    assertThrows(IllegalArgumentException::class.java) {
      state.committed(DocumentVersion(1L), HistoryPosition(2L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      state.reloaded(DocumentVersion(2L), HistoryPosition(2L), 0L)
    }
  }
}
