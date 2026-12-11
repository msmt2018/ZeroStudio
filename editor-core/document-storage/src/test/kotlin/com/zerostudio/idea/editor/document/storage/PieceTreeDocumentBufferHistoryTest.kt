package com.zerostudio.idea.editor.document.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import com.zerostudio.idea.editor.api.document.DocumentHistoryPolicy
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation

class PieceTreeDocumentBufferHistoryTest {
  @Test
  fun undoAndRedoMoveOneCursorAndRestoreTheSavedState() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val savedPosition = buffer.historyState.currentPosition
      assertFalse(buffer.historyState.isDirty)

      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 2, 1, 3), "B")))
      val editedPosition = buffer.historyState.currentPosition
      assertNotEquals(savedPosition, editedPosition)
      assertEquals("aBc", buffer.lineContent(1))
      assertTrue(buffer.historyState.isDirty)
      assertEquals(1, buffer.historyState.undoStepCount)
      assertEquals(0, buffer.historyState.redoStepCount)

      assertTrue(buffer.undo())
      assertEquals("abc", buffer.lineContent(1))
      assertEquals(savedPosition, buffer.historyState.currentPosition)
      assertFalse(buffer.historyState.isDirty)
      assertEquals(0, buffer.historyState.undoStepCount)
      assertEquals(1, buffer.historyState.redoStepCount)

      assertTrue(buffer.redo())
      assertEquals("aBc", buffer.lineContent(1))
      assertEquals(editedPosition, buffer.historyState.currentPosition)
      assertTrue(buffer.historyState.isDirty)
    } finally {
      buffer.close()
    }
  }

  @Test
  fun editingAfterUndoTruncatesRedoBranchAndUsesANewIdentity() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 4, 1, 4), "x")))
      val discardedBranch = buffer.captureHistoryCheckpoint()
      assertEquals("abcx", buffer.lineContent(1))

      assertTrue(buffer.undo())
      assertEquals("abc", buffer.lineContent(1))

      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 4, 1, 4), "y")))
      assertEquals("abcy", buffer.lineContent(1))
      assertFalse(buffer.redo())
      assertEquals(1, buffer.historyState.undoStepCount)
      assertEquals(0, buffer.historyState.redoStepCount)
      assertNotEquals(discardedBranch.position, buffer.historyState.currentPosition)
      assertFalse(buffer.markSaved(discardedBranch))
    } finally {
      buffer.close()
    }
  }

  @Test
  fun asynchronousSaveOfOlderReachableStateDoesNotClearNewerEdits() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val saveStarted = buffer.captureHistoryCheckpoint()
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 4, 1, 4), "!")))

      assertTrue(buffer.markSaved(saveStarted))
      assertTrue(buffer.historyState.isDirty)
      assertNotEquals(saveStarted.position, buffer.historyState.currentPosition)
    } finally {
      buffer.close()
    }
  }

  @Test
  fun snapshotAndSaveCheckpointAreCapturedAtOneAtomicVersion() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 4, 1, 4), "!")))
      val captured = buffer.snapshotWithHistoryCheckpoint()

      assertEquals(captured.snapshot.versionId, captured.historyCheckpoint.documentVersion)
      assertEquals(buffer.historyState.currentPosition, captured.historyCheckpoint.position)
    } finally {
      buffer.close()
    }
  }

  @Test
  fun appliesCanonicalUtf8ByteEditsAndRejectsStaleVersions() {
    val buffer = PieceTreeDocumentBuffer.fromText("A😀é\\nZ")
    try {
      val expectedVersion = buffer.version
      val receipt = buffer.applyByteEdits(
        expectedVersion,
        listOf(
          TextEdit(TextRange(TextOffset(1), TextOffset(5)), "X"),
        ),
      )
      assertEquals(1, receipt?.changedOperationCount)
      assertEquals("AXé", buffer.lineContent(1))
      assertEquals(null, buffer.applyByteEdits(expectedVersion, listOf(
        TextEdit(TextRange(TextOffset(1), TextOffset(2)), "Y"),
      )))
      assertTrue(buffer.undo())
      assertEquals("A😀é", buffer.lineContent(1))
    } finally {
      buffer.close()
    }
  }

  @Test
  fun byteEditsRejectRangesInsideUnicodeScalars() {
    val buffer = PieceTreeDocumentBuffer.fromText("A😀é")
    try {
      assertThrows(IllegalArgumentException::class.java) {
        buffer.applyByteEdits(
          buffer.version,
          listOf(TextEdit(TextRange(TextOffset(2), TextOffset(5)), "X")),
        )
      }
      assertEquals("A😀é", buffer.lineContent(1))
    } finally {
      buffer.close()
    }
  }

  @Test
  fun historyPolicyPrunesOldestReachableStatesWithoutBreakingUndoCursor() {
    val buffer = PieceTreeDocumentBuffer.fromText("a")
    try {
      buffer.configureHistory(
        DocumentHistoryPolicy(
          maxSteps = 1,
          maxPayloadBytes = Long.MAX_VALUE,
          maxRetainedStorageBytes = Long.MAX_VALUE,
        ),
      )
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 2, 1, 2), "b")))
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 3, 1, 3), "c")))
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 4, 1, 4), "d")))
      assertEquals(1, buffer.historyState.undoStepCount)
      assertEquals(0, buffer.historyState.redoStepCount)
      assertTrue(buffer.undo())
      assertEquals("abc", buffer.lineContent(1))
      assertFalse(buffer.undo())
    } finally {
      buffer.close()
    }
  }

  @Test
  fun checkpointCannotBeAppliedToAnotherDocumentBuffer() {
    val first = PieceTreeDocumentBuffer.fromText("first")
    val second = PieceTreeDocumentBuffer.fromText("second")
    try {
      val checkpoint = first.captureHistoryCheckpoint()
      assertFalse(second.markSaved(checkpoint))
    } finally {
      first.close()
      second.close()
    }
  }
}
