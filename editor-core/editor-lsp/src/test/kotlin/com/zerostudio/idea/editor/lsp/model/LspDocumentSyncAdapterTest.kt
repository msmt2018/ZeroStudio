package com.zerostudio.idea.editor.lsp.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.eclipse.lsp4j.PositionEncodingKind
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
    val result = LspDocumentSyncAdapter.createDidChange(
      uri = "file:///workspace/a.txt",
      transaction = replaceMiddle(),
      snapshotBeforeEdit = StringSnapshot("abc", 1),
      mode = LspDocumentSyncMode.FULL,
      snapshotAfterEdit = StringSnapshot("aXc", 2),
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
  fun incrementalSyncUsesNegotiatedUtf8Utf16AndUtf32Coordinates() = runBlocking {
    val snapshot = StringSnapshot("a😀b", 1)
    val transaction = EditTransaction(
      expectedVersion = DocumentVersion(1),
      edits = listOf(
        TextEdit(TextRange(TextOffset(1), TextOffset(5)), "X"),
      ),
    )

    val expected = listOf(
      PositionEncodingKind.UTF8 to (1 to 5),
      PositionEncodingKind.UTF16 to (1 to 3),
      PositionEncodingKind.UTF32 to (1 to 2),
    )
    expected.forEach { (encoding, range) ->
      val result = LspDocumentSyncAdapter.createDidChange(
        uri = "file:///workspace/unicode.txt",
        transaction = transaction,
        snapshotBeforeEdit = snapshot,
        mode = LspDocumentSyncMode.INCREMENTAL,
        positionEncoding = encoding,
      )
      assertTrue(result is LspDocumentChangePlan.Ready)
      val event = (result as LspDocumentChangePlan.Ready).params.contentChanges.single()
      assertEquals(range.first, event.range.start.character.toInt())
      assertEquals(range.second, event.range.end.character.toInt())
      assertEquals("X", event.text)
    }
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
    edits = listOf(TextEdit(TextRange(TextOffset(1), TextOffset(2)), "X")),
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

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      require(maxBytes > 0)
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt().coerceAtMost(start + maxBytes)
      return TextChunk(
        TextRange(TextOffset(start.toLong()), TextOffset(end.toLong())),
        String(bytes, start, end - start, Charsets.UTF_8),
        end == range.end.byteOffset.toInt(),
      )
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      require(coordinate.line == 0L)
      var column = 0L
      var byteOffset = 0L
      var index = 0
      while (index < value.length && column < coordinate.column) {
        val codePoint = Character.codePointAt(value, index)
        val width = when (coordinate.encoding) {
          TextCoordinateEncoding.UTF8 -> utf8Width(codePoint).toLong()
          TextCoordinateEncoding.UTF16 -> Character.charCount(codePoint).toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        require(column + width <= coordinate.column)
        column += width
        byteOffset += utf8Width(codePoint)
        index += Character.charCount(codePoint)
      }
      require(column == coordinate.column)
      return TextOffset(byteOffset)
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      require(offset.byteOffset in 0L..byteLength)
      var byteOffset = 0L
      var column = 0L
      var index = 0
      while (index < value.length && byteOffset < offset.byteOffset) {
        val codePoint = Character.codePointAt(value, index)
        byteOffset += utf8Width(codePoint)
        column += when (encoding) {
          TextCoordinateEncoding.UTF8 -> utf8Width(codePoint).toLong()
          TextCoordinateEncoding.UTF16 -> Character.charCount(codePoint).toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        index += Character.charCount(codePoint)
      }
      require(byteOffset == offset.byteOffset)
      return TextCoordinate(0L, column, encoding)
    }

    private fun utf8Width(codePoint: Int): Int = when {
      codePoint <= 0x7f -> 1
      codePoint <= 0x7ff -> 2
      codePoint <= 0xffff -> 3
      else -> 4
    }

    override fun close() = Unit
  }
}
