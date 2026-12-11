package com.zerostudio.idea.editorcore.sora.cursor

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.Cursor
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.TextOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SoraCursorAdapterTest {
  private class AsciiWindowMapper(
    override val documentVersion: DocumentVersion = DocumentVersion(7),
  ) : SoraCursorCoordinateMapper {
    override fun toDocumentOffset(position: SoraCursorPosition): TextOffset {
      require(position.line in 0..1)
      require(position.columnUtf16 in 0..3)
      return TextOffset(if (position.line == 0) position.columnUtf16.toLong()
      else 4L + position.columnUtf16)
    }

    override fun toSoraPosition(offset: TextOffset): SoraCursorPosition =
      if (offset.byteOffset <= 3L) {
        SoraCursorPosition(0, offset.byteOffset.toInt())
      } else {
        SoraCursorPosition(1, (offset.byteOffset - 4L).toInt())
      }
  }

  @Test
  fun readsSoraDirectionalSelectionIntoGlobalByteOffsets() {
    val content = Content("abc\ndef")
    val soraCursor = Cursor(content)
    soraCursor.setLeft(0, 1)
    soraCursor.setRight(0, 3)
    soraCursor.setSelectionDirection(Cursor.DIRECTION_RTL)

    val result = SoraCursorAdapter().read(
      soraCursor,
      EditorCursorId("primary"),
      AsciiWindowMapper(),
      DocumentVersion(7),
    )

    assertEquals(TextOffset(3), result.anchor)
    assertEquals(TextOffset(1), result.active)
    assertTrue(result.isReversed)
  }

  @Test
  fun writesGlobalByteOffsetsBackToSoraUtf16Coordinates() {
    val content = Content("abc\ndef")
    val soraCursor = Cursor(content)
    val state = EditorCursor(
      id = EditorCursorId("primary"),
      anchor = TextOffset(1),
      active = TextOffset(3),
    )

    SoraCursorAdapter().write(
      soraCursor,
      state,
      AsciiWindowMapper(),
      DocumentVersion(7),
    )

    assertEquals(0, soraCursor.getLeftLine())
    assertEquals(1, soraCursor.getLeftColumn())
    assertEquals(0, soraCursor.getRightLine())
    assertEquals(3, soraCursor.getRightColumn())
    assertEquals(Cursor.DIRECTION_LTR, soraCursor.getSelectionDirection())
  }

  @Test
  fun mapsNonBmpUtf16ColumnsToCanonicalUtf8ByteOffsets() {
    val content = Content("a😀b")
    val soraCursor = Cursor(content)
    soraCursor.setLeft(0, 1)
    soraCursor.setRight(0, 3)
    soraCursor.setSelectionDirection(Cursor.DIRECTION_LTR)

    val mapper = object : SoraCursorCoordinateMapper {
      override val documentVersion = DocumentVersion(8)
      override fun toDocumentOffset(position: SoraCursorPosition): TextOffset {
        require(position.line == 0)
        return TextOffset(
          when (position.columnUtf16) {
            0 -> 0L
            1 -> 1L
            3 -> 5L
            4 -> 6L
            else -> error("Position splits a Unicode scalar")
          },
        )
      }

      override fun toSoraPosition(offset: TextOffset): SoraCursorPosition =
        SoraCursorPosition(
          0,
          when (offset.byteOffset) {
            0L -> 0
            1L -> 1
            5L -> 3
            6L -> 4
            else -> error("Offset splits a UTF-8 scalar")
          },
        )
    }

    val adapter = SoraCursorAdapter()
    val state = adapter.read(
      soraCursor,
      EditorCursorId("primary"),
      mapper,
      DocumentVersion(8),
    )
    assertEquals(TextOffset(1), state.anchor)
    assertEquals(TextOffset(5), state.active)

    adapter.write(soraCursor, state, mapper, DocumentVersion(8))
    assertEquals(1, soraCursor.getLeftColumn())
    assertEquals(3, soraCursor.getRightColumn())
  }

  @Test
  fun rejectsStaleCoordinateMapperBeforeReadingOrWriting() {
    val content = Content("abc")
    val soraCursor = Cursor(content)
    val adapter = SoraCursorAdapter()
    val stale = AsciiWindowMapper(DocumentVersion(6))

    assertThrows(IllegalStateException::class.java) {
      adapter.read(soraCursor, EditorCursorId("primary"), stale, DocumentVersion(7))
    }
    assertThrows(IllegalStateException::class.java) {
      adapter.write(
        soraCursor,
        EditorCursor(EditorCursorId("primary"), TextOffset(0), TextOffset(0)),
        stale,
        DocumentVersion(7),
      )
    }
  }
}
