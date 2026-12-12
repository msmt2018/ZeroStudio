package com.zerostudio.idea.editorcore.compose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorLineIndexTest {
  @Test
  fun indexesEmptyTextAndTrailingNewline() {
    val empty = EditorLineIndex.build("")
    assertEquals(1, empty.lineCount)
    assertEquals(0, empty.lineStart(0))
    assertEquals(0, empty.lineContentEnd(0))
    assertEquals(0, empty.lineAt(0))

    val trailing = EditorLineIndex.build("first\n")
    assertEquals(2, trailing.lineCount)
    assertEquals(6, trailing.lineStart(1))
    assertEquals(6, trailing.lineContentEnd(1))
    assertEquals(1, trailing.lineAt(6))
  }

  @Test
  fun treatsCrLfAsOneTerminatorAndSupportsMixedLineEndings() {
    val index = EditorLineIndex.build("a\r\nb\rc\n")
    assertEquals(4, index.lineCount)
    assertEquals(0, index.lineStart(0))
    assertEquals(1, index.lineContentEnd(0))
    assertEquals(3, index.lineStart(1))
    assertEquals(4, index.lineContentEnd(1))
    assertEquals(5, index.lineStart(2))
    assertEquals(6, index.lineContentEnd(2))
    assertEquals(7, index.lineStart(3))
    assertEquals(0, index.lineAt(1))
    assertEquals(1, index.lineAt(3))
    assertEquals(3, index.lineAt(7))
  }

  @Test
  fun mapsUtf16OffsetsAndGlobalDocumentLines() {
    val index = EditorLineIndex.build("A😀\nB", firstDocumentLine = 40L)
    assertEquals(2, index.lineCount)
    assertEquals(4, index.lineStart(1))
    assertEquals(0, index.lineAt(2))
    assertEquals(1, index.lineAt(4))
    assertEquals(41L, index.documentLineAt(4))
  }

  @Test
  fun computesClampedViewportRangeWithOverscan() {
    val index = EditorLineIndex.build((0 until 20).joinToString("\n") { "line-$it" })
    assertEquals(0..5, index.visibleLines(firstVisibleLine = 2, visibleLineCount = 2, overscan = 3))
    assertEquals(16..19, index.visibleLines(firstVisibleLine = 19, visibleLineCount = 1, overscan = 3))
    assertTrue(index.visibleLines(0, 1).first == 0)
  }
}
