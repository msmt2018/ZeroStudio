package com.zerostudio.idea.editorcore.sora.cursor

import io.github.rosemoe.sora.text.Content
import io.github.rosemoe.sora.text.Cursor
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.TextOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SoraContentCursorCoordinateMapperTest {

  @Test
  fun mapsUtf16ColumnsToCanonicalUtf8OffsetsAcrossBoundedLines() {
    val content = Content("a😀b\r\nsecond")
    val mapper = SoraContentCursorCoordinateMapper(
      content = content,
      documentVersion = DocumentVersion(12),
      lineStartOffsets = longArrayOf(100L, 108L),
    )

    assertEquals(TextOffset(100L), mapper.toDocumentOffset(SoraCursorPosition(0, 0)))
    assertEquals(TextOffset(101L), mapper.toDocumentOffset(SoraCursorPosition(0, 1)))
    assertEquals(TextOffset(105L), mapper.toDocumentOffset(SoraCursorPosition(0, 3)))
    assertEquals(TextOffset(108L), mapper.toDocumentOffset(SoraCursorPosition(1, 0)))
    assertEquals(TextOffset(110L), mapper.toDocumentOffset(SoraCursorPosition(1, 2)))
  }

  @Test
  fun mapsUtf8OffsetsBackToUtf16ColumnsWithoutSplittingScalars() {
    val content = Content("a😀b\r\nsecond")
    val mapper = SoraContentCursorCoordinateMapper(
      content,
      DocumentVersion(12),
      longArrayOf(100L, 108L),
    )

    assertEquals(SoraCursorPosition(0, 0), mapper.toSoraPosition(TextOffset(100L)))
    assertEquals(SoraCursorPosition(0, 1), mapper.toSoraPosition(TextOffset(101L)))
    assertEquals(SoraCursorPosition(0, 3), mapper.toSoraPosition(TextOffset(105L)))
    assertEquals(SoraCursorPosition(0, 4), mapper.toSoraPosition(TextOffset(106L)))
    assertEquals(SoraCursorPosition(1, 2), mapper.toSoraPosition(TextOffset(110L)))
  }

  @Test
  fun rejectsPositionsInsideSurrogatePairsAndUtf8Scalars() {
    val content = Content("a😀b")
    val mapper = SoraContentCursorCoordinateMapper(
      content,
      DocumentVersion(1),
      longArrayOf(40L),
    )

    assertThrows(IllegalArgumentException::class.java) {
      mapper.toDocumentOffset(SoraCursorPosition(0, 2))
    }
    assertThrows(IllegalArgumentException::class.java) {
      mapper.toSoraPosition(TextOffset(42L))
    }
  }

  @Test
  fun rejectsOffsetsInsideLineTerminatorsAndOutsideWindow() {
    val content = Content("abc\r\ndef")
    val mapper = SoraContentCursorCoordinateMapper(
      content,
      DocumentVersion(4),
      longArrayOf(10L, 15L),
    )

    assertThrows(IllegalArgumentException::class.java) {
      mapper.toSoraPosition(TextOffset(14L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      mapper.toSoraPosition(TextOffset(9L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      mapper.toDocumentOffset(SoraCursorPosition(2, 0))
    }
  }

  @Test
  fun copiesLineStartTableAndRejectsChangedSoraContent() {
    val content = Content("first\nsecond")
    val offsets = longArrayOf(20L, 26L)
    val mapper = SoraContentCursorCoordinateMapper(content, DocumentVersion(8), offsets)
    offsets[0] = 900L

    assertEquals(TextOffset(20L), mapper.toDocumentOffset(SoraCursorPosition(0, 0)))

    content.insert(0, 0, "x")
    assertThrows(IllegalStateException::class.java) {
      mapper.toDocumentOffset(SoraCursorPosition(0, 0))
    }
  }

  @Test
  fun cursorAdapterUsesTheConcreteSoraContentMapperForRoundTrips() {
    val content = Content("a😀b\\r\\nsecond")
    val mapper = SoraContentCursorCoordinateMapper(
      content,
      DocumentVersion(12),
      longArrayOf(100L, 108L),
    )
    val soraCursor = Cursor(content)
    soraCursor.setLeft(0, 1)
    soraCursor.setRight(0, 3)
    soraCursor.setSelectionDirection(Cursor.DIRECTION_LTR)

    val adapter = SoraCursorAdapter()
    val state = adapter.read(
      soraCursor,
      EditorCursorId("primary"),
      mapper,
      DocumentVersion(12),
    )

    assertEquals(TextOffset(101L), state.anchor)
    assertEquals(TextOffset(105L), state.active)

    adapter.write(soraCursor, state, mapper, DocumentVersion(12))
    assertEquals(1, soraCursor.getLeftColumn())
    assertEquals(3, soraCursor.getRightColumn())
  }

  @Test
  fun requiresOneStrictlyIncreasingStartPerSoraLine() {
    val content = Content("first\nsecond")

    assertThrows(IllegalArgumentException::class.java) {
      SoraContentCursorCoordinateMapper(content, DocumentVersion(1), longArrayOf(0L))
    }
    assertThrows(IllegalArgumentException::class.java) {
      SoraContentCursorCoordinateMapper(content, DocumentVersion(1), longArrayOf(10L, 10L))
    }
  }
}
