package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentTransactionCoordinatorTest {
  @Test
  fun commitsAtomicEditAndReportsPostCommitRanges() {
    val storage = PieceTreeDocumentBuffer.fromText("A😀B")
    val coordinator = DocumentTransactionCoordinator(DocumentId("transaction:commit"), storage)
    try {
      val version = DocumentVersion(storage.version.toLong())
      val result = coordinator.apply(
        EditTransaction(
          expectedVersion = version,
          edits = listOf(TextEdit(TextRange(TextOffset(1L), TextOffset(5L)), "xy")),
        ),
      )

      assertTrue(result is EditApplyResult.Applied)
      val change = (result as EditApplyResult.Applied).change
      assertEquals(version, change.previousVersion)
      assertEquals(DocumentVersion(storage.version.toLong()), change.newVersion)
      assertEquals(TextRange(TextOffset(1L), TextOffset(3L)), change.changedRanges.single())
      assertEquals("AxyB", storage.readWindow(0L, 16).text)
      assertTrue(coordinator.state.isDirty)
    } finally {
      coordinator.close()
      storage.close()
    }
  }

  @Test
  fun rejectsStaleExpectedVersionWithoutMutatingStorage() {
    val storage = PieceTreeDocumentBuffer.fromText("abc")
    val coordinator = DocumentTransactionCoordinator(DocumentId("transaction:stale"), storage)
    try {
      val version = DocumentVersion(storage.version.toLong())
      val first = coordinator.apply(
        EditTransaction(version, listOf(TextEdit(TextRange(TextOffset(0L), TextOffset(1L)), "x"))),
      )
      assertTrue(first is EditApplyResult.Applied)

      val second = coordinator.apply(
        EditTransaction(version, listOf(TextEdit(TextRange(TextOffset(1L), TextOffset(2L)), "y"))),
      )
      assertTrue(second is EditApplyResult.VersionConflict)
      assertEquals("xbc", storage.readWindow(0L, 16).text)
    } finally {
      coordinator.close()
      storage.close()
    }
  }

  @Test
  fun rejectsScalarInteriorAndReadOnlyTransactions() {
    val storage = PieceTreeDocumentBuffer.fromText("A😀B")
    val coordinator = DocumentTransactionCoordinator(DocumentId("transaction:boundary"), storage)
    val readOnlyStorage = PieceTreeDocumentBuffer.fromText("abc")
    val readOnly = DocumentTransactionCoordinator(
      DocumentId("transaction:readonly"),
      readOnlyStorage,
      isReadOnly = true,
    )
    try {
      val version = DocumentVersion(storage.version.toLong())
      val invalid = coordinator.apply(
        EditTransaction(
          version,
          listOf(TextEdit(TextRange(TextOffset(2L), TextOffset(3L)), "x")),
        ),
      )
      assertTrue(invalid is EditApplyResult.Rejected)
      assertEquals("A😀B", storage.readWindow(0L, 16).text)

      val readOnlyStorageVersion = readOnly.state.version
      val rejected = readOnly.apply(
        EditTransaction(
          readOnlyStorageVersion,
          listOf(TextEdit(TextRange(TextOffset(0L), TextOffset(1L)), "x")),
        ),
      )
      assertTrue(rejected is EditApplyResult.Rejected)
    } finally {
      coordinator.close()
      storage.close()
      readOnly.close()
      readOnlyStorage.close()
    }
  }

  @Test
  fun saveCompletionIsBoundToCapturedGenerationAndExactVersion() {
    val storage = PieceTreeDocumentBuffer.fromText("abc")
    val coordinator = DocumentTransactionCoordinator(DocumentId("transaction:save"), storage)
    try {
      val generation = coordinator.state.generation
      val version = coordinator.state.version
      val committed = coordinator.apply(
        EditTransaction(
          version,
          listOf(TextEdit(TextRange(TextOffset(0L), TextOffset(1L)), "z")),
        ),
      ) as EditApplyResult.Applied

      assertEquals(
        DocumentTransactionCoordinator.SaveCompletion.OLDER_VERSION_SAVED,
        coordinator.onSaveCompleted(version, generation),
      )
      assertTrue(coordinator.state.isDirty)
      assertEquals(
        DocumentTransactionCoordinator.SaveCompletion.CURRENT_VERSION_SAVED,
        coordinator.onSaveCompleted(committed.change.newVersion, generation),
      )
      assertFalse(coordinator.state.isDirty)

      coordinator.resetAfterReplacement(
        replacementVersion = coordinator.state.version,
        nextGeneration = generation + 1L,
        initiallySaved = true,
      )
      assertEquals(
        DocumentTransactionCoordinator.SaveCompletion.STALE_GENERATION,
        coordinator.onSaveCompleted(committed.change.newVersion, generation),
      )
    } finally {
      coordinator.close()
      storage.close()
    }
  }
}
