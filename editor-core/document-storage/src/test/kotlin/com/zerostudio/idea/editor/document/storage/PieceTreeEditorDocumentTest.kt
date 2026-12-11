package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.DocumentHistoryPolicy
import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceTreeEditorDocumentTest {

  @Test
  fun appliesUtf8TransactionsAndPublishesOnlyCommittedChanges() = runBlocking {
    val document = createDocument("A😀é")
    try {
      var notifications = 0
      val subscription = document.addChangeListener { notifications++ }
      val initialVersion = document.version
      val applied = document.apply(
        EditTransaction(
          expectedVersion = initialVersion,
          edits = listOf(TextEdit(TextRange(TextOffset(1), TextOffset(5)), "X")),
        ),
      )
      assertTrue(applied is EditApplyResult.Applied)
      assertEquals(1, notifications)
      assertEquals("AXé", document.snapshot().use { snapshot ->
        runBlocking { snapshot.read(TextRange(TextOffset(0), TextOffset(4))).text }
      })

      val stale = document.apply(
        EditTransaction(
          expectedVersion = initialVersion,
          edits = listOf(TextEdit(TextRange(TextOffset(1), TextOffset(2)), "Y")),
        ),
      )
      assertTrue(stale is EditApplyResult.VersionConflict)
      assertEquals(1, notifications)
      subscription.close()
    } finally {
      document.close()
    }
  }

  @Test
  fun groupedEditsCommitAsOneUndoStepAndRollbackDoesNotMutate() = runBlocking {
    val document = createDocument("abcd")
    try {
      val base = document.version
      val group = document.history.beginGroup("replace-two-ranges")
      group.add(
        EditTransaction(
          expectedVersion = base,
          edits = listOf(TextEdit(TextRange(TextOffset(0), TextOffset(1)), "A")),
        ),
      )
      group.add(
        EditTransaction(
          expectedVersion = base,
          edits = listOf(TextEdit(TextRange(TextOffset(3), TextOffset(4)), "D")),
        ),
      )
      group.commit()

      assertEquals(1, document.history.state.undoStepCount)
      assertEquals("AbcD", document.snapshot().use { snapshot ->
        runBlocking { snapshot.read(TextRange(TextOffset(0), TextOffset(4))).text }
      })
      assertTrue(document.undo() is HistoryOperationResult.Applied)
      assertEquals("abcd", document.snapshot().use { snapshot ->
        runBlocking { snapshot.read(TextRange(TextOffset(0), TextOffset(4))).text }
      })

      val rollback = document.history.beginGroup("discard")
      rollback.add(
        EditTransaction(
          expectedVersion = document.version,
          edits = listOf(TextEdit(TextRange(TextOffset(0), TextOffset(1)), "Z")),
        ),
      )
      rollback.rollback()
      assertEquals("abcd", document.snapshot().use { snapshot ->
        runBlocking { snapshot.read(TextRange(TextOffset(0), TextOffset(4))).text }
      })
    } finally {
      document.close()
    }
  }

  @Test
  fun asynchronousSaveMarksCapturedHistoryStateNotNewerEdits() = runBlocking {
    val entered = CompletableDeferred<DocumentVersion>()
    val release = CompletableDeferred<Unit>()
    val storage = PieceTreeDocumentBuffer.fromText("abc")
    val document = PieceTreeEditorDocument(
      id = DocumentId("save-race"),
      storage = storage,
      saveHandler = DocumentSaveHandler { snapshot ->
        entered.complete(snapshot.version)
        release.await()
        SaveResult.Saved(snapshot.version)
      },
    )
    try {
      val saving = async { document.save() }
      val savedVersion = entered.await()
      val edit = document.apply(
        EditTransaction(
          expectedVersion = document.version,
          edits = listOf(TextEdit(TextRange(TextOffset(3), TextOffset(3)), "!")),
        ),
      )
      assertTrue(edit is EditApplyResult.Applied)
      release.complete(Unit)

      assertEquals(SaveResult.Saved(savedVersion), saving.await())
      assertTrue(document.isDirty)
      assertEquals(1, document.history.state.undoStepCount)
    } finally {
      release.complete(Unit)
      document.close()
    }
  }

  @Test
  fun snapshotsRemainReadableAfterDocumentOwnerCloses() = runBlocking {
    val document = createDocument("immutable")
    val snapshot = document.snapshot()
    document.close()
    try {
      assertEquals(
        "immutable",
        snapshot.read(TextRange(TextOffset(0), TextOffset(9))).text,
      )
    } finally {
      snapshot.close()
    }
  }

  @Test
  fun historyPolicyIsAppliedToTheDocumentOwner() {
    val storage = PieceTreeDocumentBuffer.fromText("a")
    val document = PieceTreeEditorDocument(
      id = DocumentId("history-policy"),
      storage = storage,
      saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
      historyPolicy = DocumentHistoryPolicy(
        maxSteps = 2,
        maxPayloadBytes = Long.MAX_VALUE,
        maxRetainedStorageBytes = Long.MAX_VALUE,
      ),
    )
    try {
      repeat(3) { index ->
        runBlocking {
          document.apply(
            EditTransaction(
              expectedVersion = document.version,
              edits = listOf(
                TextEdit(
                  TextRange(TextOffset(document.byteLength), TextOffset(document.byteLength)),
                  ('b'.code + index).toChar().toString(),
                ),
              ),
            ),
          )
        }
      }
      assertEquals(2, document.history.state.undoStepCount)
      assertFalse(document.history.state.canRedo)
    } finally {
      document.close()
    }
  }

  private fun createDocument(text: String): PieceTreeEditorDocument =
    PieceTreeEditorDocument(
      id = DocumentId("editor-document-test"),
      storage = PieceTreeDocumentBuffer.fromText(text),
      saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
    )
}
