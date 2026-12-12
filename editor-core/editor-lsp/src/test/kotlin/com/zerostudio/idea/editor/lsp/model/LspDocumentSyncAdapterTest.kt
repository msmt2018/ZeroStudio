package com.zerostudio.idea.editor.lsp.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LspDocumentSyncAdapterTest {
  @Test
  fun defersFullDocumentOpenWhenSizeExceedsLimit() = runBlocking {
    val result = LspDocumentSyncAdapter.createDidOpen(
      uri = "file:///workspace/a.txt",
      languageId = "plaintext",
      snapshot = StringSnapshot("abc", 1),
      maxBytes = 2,
    )
    assertTrue(result is LspDocumentOpenPlan.Deferred)
  }

  @Test
  fun didOpenRemainsAvailableWhenChangeSyncIsDisabledButOpenCloseIsNegotiated() = runBlocking {
    val result = LspDocumentSyncAdapter.createDidOpen(
      uri = "file:///workspace/a.txt",
      languageId = "plaintext",
      snapshot = StringSnapshot("abc", 1),
      maxBytes = 16,
    )
    assertTrue(result is LspDocumentOpenPlan.Ready)
    assertEquals("abc", (result as LspDocumentOpenPlan.Ready).params.textDocument.text)
  }

  @Test
  fun fullSyncUsesPostEditTextAndNoRange() = runBlocking {
    val before = StringSnapshot("abc", 1)
    val after = StringSnapshot("aXc", 2)
    val transaction = replaceMiddle()

    val result = LspDocumentSyncAdapter.createDidChange(
      uri = "file:///workspace/a.txt",
      transaction = transaction,
      snapshotBeforeEdit = before,
      mode = LspDocumentSyncMode.FULL,
      snapshotAfterEdit = after,
      maxBytes = 16,
    )

    assertTrue(result is LspDocumentChangePlan.Ready)
    val event = (result as LspDocumentChangePlan.Ready).params.contentChanges.single()
    assertNull(event.range)
    assertEquals("aXc", event.text)
    assertEquals(2, result.params.textDocument.version.toInt())
  }

  @Test
  fun incrementalSyncUsesPreEditCoordinates() = runBlocking {
    val result = LspDocumentSyncAdapter.createDidChange(
      uri = "file:///workspace/a.txt",
      transaction = replaceMiddle(),
      snapshotBeforeEdit = StringSnapshot("abc", 1),
      mode = LspDocumentSyncMode.INCREMENTAL,
    )

    assertTrue(result is LspDocumentChangePlan.Ready)
    val event = (result as LspDocumentChangePlan.Ready).params.contentChanges.single()
    assertEquals(1, event.range.start.character.toInt())
    assertEquals(2, event.range.end.character.toInt())
    assertEquals("X", event.text)
  }

  @Test
  fun noneSyncModeNeverEmitsDocumentChanges() = runBlocking {
    val result = LspDocumentSyncAdapter.createDidChange(
      uri = "file:///workspace/a.txt",
      transaction = replaceMiddle(),
      snapshotBeforeEdit = StringSnapshot("abc", 1),
      mode = LspDocumentSyncMode.NONE,
    )
    assertTrue(result is LspDocumentChangePlan.Deferred)
  }

  private fun replaceMiddle() = EditTransaction(
    expectedVersion = DocumentVersion(1),
    edits = listOf(
      TextEdit(
        range = TextRange(TextOffset(1), TextOffset(2)),
        replacement = "X",
      ),
    ),
  )

  private class StringSnapshot(
    private val value: String,
    override val version: DocumentVersion,
  ) : DocumentSnapshot {
    private val bytes = value.toByteArray(Charsets.UTF_8)
    override val documentId = DocumentId("test")
    override val byteLength = bytes.size.toLong()
    override val lineCount = 1L
    override val metadata = DocumentMetadata()

    override suspend fun read(range: TextRange): TextChunk {
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt()
      return TextChunk(range, String(bytes, start, end - start, Charsets.UTF_8), true)
    }

    override suspend fun offsetAt(position: TextPosition): TextOffset =
      TextOffset(position.columnUtf16.toLong())

    override suspend fun positionAt(offset: TextOffset): TextPosition =
      TextPosition(0, offset.byteOffset.toInt())
  }
}
