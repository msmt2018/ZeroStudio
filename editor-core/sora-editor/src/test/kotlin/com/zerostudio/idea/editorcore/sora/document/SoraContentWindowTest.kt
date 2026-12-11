package com.zerostudio.idea.editorcore.sora.document

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editorcore.sora.cursor.SoraCursorPosition
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoraContentWindowTest {

  @Test
  fun createsVersionPinnedSoraProjectionAndMapsUnicodeOffsets() = runBlocking {
    val snapshot = TestSnapshot("a😀b\r\nsecond")
    val window = SoraContentWindow.open(snapshot, TextOffset(0), maxBytes = 64)

    assertEquals("a😀b\r\nsecond", window.content.toString())
    assertEquals(DocumentVersion(7), window.documentVersion)
    assertEquals(TextOffset(0), window.cursorMapper.toDocumentOffset(SoraCursorPosition(0, 0)))
    assertEquals(TextOffset(5), window.cursorMapper.toDocumentOffset(SoraCursorPosition(0, 3)))
    assertEquals(TextOffset(8), window.cursorMapper.toDocumentOffset(SoraCursorPosition(1, 0)))
    assertEquals(SoraCursorPosition(1, 2), window.cursorMapper.toSoraPosition(TextOffset(10)))
    assertFalse(snapshot.closed)

    window.close()
    window.close()
    assertTrue(snapshot.closed)
  }

  @Test
  fun rejectsOutOfDocumentStartAndReleasesTransferredLease() = runBlocking {
    val snapshot = TestSnapshot("text")

    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        SoraContentWindow.open(snapshot, TextOffset(snapshot.byteLength + 1L), maxBytes = 16)
      }
    }

    assertTrue(snapshot.closed)
  }

  @Test
  fun rejectsWindowLargerThanSoraCompatibilityBudgetAndReleasesLease() = runBlocking {
    val snapshot = TestSnapshot("text")

    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      runBlocking {
        SoraContentWindow.open(
          snapshot,
          TextOffset(0),
          maxBytes = SoraContentWindow.DEFAULT_MAX_WINDOW_BYTES + 1,
        )
      }
    }

    assertTrue(snapshot.closed)
  }

  private class TestSnapshot(
    private val text: String,
  ) : DocumentSnapshot {
    override val documentId = DocumentId("sora-window-test")
    override val version = DocumentVersion(7)
    override val byteLength = text.toByteArray(Charsets.UTF_8).size.toLong()
    override val lineCount = 2L
    override val metadata = DocumentMetadata()
    var closed = false
      private set

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      check(!closed)
      require(range.start.byteOffset == 0L)
      require(maxBytes >= byteLength)
      return TextChunk(range, text, true)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      check(!closed)
      return when (coordinate.line) {
        0L -> TextOffset(coordinate.column)
        1L -> TextOffset(8L + coordinate.column)
        else -> throw IllegalArgumentException("Unknown test line")
      }
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      check(!closed)
      require(encoding == TextCoordinateEncoding.UTF16)
      return if (offset.byteOffset <= 6L) {
        TextCoordinate(0L, when (offset.byteOffset) {
          0L -> 0L
          1L -> 1L
          5L -> 3L
          6L -> 4L
          else -> throw IllegalArgumentException("Not a UTF-8 scalar boundary")
        }, encoding)
      } else {
        TextCoordinate(1L, offset.byteOffset - 8L, encoding)
      }
    }

    override fun close() {
      closed = true
    }
  }
}
