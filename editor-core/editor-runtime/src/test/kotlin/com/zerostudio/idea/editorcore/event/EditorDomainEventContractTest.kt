package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDomainEventContractTest {
  private val documentId = DocumentId("document:event-contract")

  @Test
  fun textTransactionCopiesAndOrdersRangesWithoutEmbeddingText() {
    val source = mutableListOf(range(10, 15), range(0, 4))
    val event = EditorTextEvent.TransactionCommitted(
      documentId = documentId,
      documentVersion = DocumentVersion(7),
      transactionId = "tx-7",
      changedRanges = source,
      editCount = 2,
      insertedUtf8Bytes = 5,
      deletedUtf8Bytes = 9,
      origin = EditorTextEvent.EditOrigin.IME,
    )
    source.clear()

    assertEquals(2, event.changedRanges.size)
    assertEquals(0L, event.changedRanges.first().start.byteOffset)
    assertEquals(10L, event.changedRanges.last().start.byteOffset)
    assertEquals(EditorTextEvent.EditOrigin.IME, event.origin)
  }

  @Test
  fun documentChangeDefensivelyCopiesCommittedRanges() {
    val source = mutableListOf(range(0, 2))
    val event = EditorDomainEvent.DocumentChanged(
      documentId = documentId,
      documentVersion = DocumentVersion(8),
      changedRanges = source,
    )
    source.clear()
    assertEquals(1, event.changedRanges.size)
    assertEquals(2L, event.changedRanges.single().end.byteOffset)
  }

  @Test(expected = IllegalArgumentException::class)
  fun textTransactionRejectsOverlappingRanges() {
    EditorTextEvent.TransactionCommitted(
      documentId = documentId,
      documentVersion = DocumentVersion(1),
      transactionId = "tx-overlap",
      changedRanges = listOf(range(0, 8), range(7, 12)),
      editCount = 2,
      insertedUtf8Bytes = 1,
      deletedUtf8Bytes = 1,
      origin = EditorTextEvent.EditOrigin.COMMAND,
    )
  }

  @Test
  fun fileOperationCopiesAffectedUrisAndRequiresFailureCode() {
    val uris = mutableListOf("content://provider/tree/a", "file:///workspace/b")
    val event = EditorFileEvent.OperationCompleted(
      operationId = "operation-42",
      operation = EditorFileEvent.OperationCompleted.Operation.MOVE,
      outcome = EditorFileEvent.OperationCompleted.Outcome.SUCCEEDED,
      sourceUri = "content://provider/tree/a",
      destinationUri = "file:///workspace/b",
      affectedUris = uris,
    )
    uris.clear()

    assertEquals(2, event.affectedUris.size)
    assertEquals("content://provider/tree/a", event.affectedUris.first())
  }

  @Test(expected = IllegalArgumentException::class)
  fun fileOperationRejectsFailureWithoutStableFailureCode() {
    EditorFileEvent.OperationCompleted(
      operationId = "operation-failed",
      operation = EditorFileEvent.OperationCompleted.Operation.DELETE,
      outcome = EditorFileEvent.OperationCompleted.Outcome.FAILED,
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun fileEventRejectsRelativeResourceUri() {
    EditorFileEvent.ResourceChanged(
      resourceUri = "../relative/path",
      change = EditorFileEvent.Change.MODIFIED,
      isDirectory = false,
    )
  }

  @Test
  fun androidLifecycleEventCarriesOnlyOpaqueHostIdentity() {
    val event = AndroidHostLifecycleChanged(
      hostId = "editor-window-1",
      transition = AndroidHostLifecycleChanged.Transition.RESUMED,
    )
    assertEquals("editor-window-1", event.hostId)
    assertTrue(event.documentId == null && event.documentVersion == null)
  }

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
