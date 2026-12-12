package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualLineIndexTest {
  @Test
  fun mapsWrappedLogicalLinesToConsecutiveVisualRows() {
    val index = VisualLineIndex(snapshot(
      row(10, 0, 0f),
      row(10, 1, 20f),
      row(10, 2, 40f),
      row(11, 0, 60f),
    ))

    assertEquals(4, index.visualLineCount)
    assertEquals(2, index.logicalLineCount)
    assertEquals(0..2, index.visualLineRangeForLogicalLine(10))
    assertEquals(3..3, index.visualLineRangeForLogicalLine(11))
    assertEquals(2, index.visualLineIndexForLogicalLine(10, 2))
    assertEquals(3, index.visualLineIndexForLogicalLine(11))
    assertEquals(11L, index.logicalLineAt(3))
  }

  @Test
  fun supportsViewportBeginningAtMiddleOfWrappedLine() {
    val index = VisualLineIndex(snapshot(
      row(500, 3, 0f),
      row(500, 4, 20f),
      row(501, 0, 40f),
    ))

    assertEquals(0..1, index.visualLineRangeForLogicalLine(500))
    assertEquals(0, index.visualLineIndexForLogicalLine(500, 3))
    assertEquals(1, index.visualLineIndexForLogicalLine(500, 4))
    assertNull(index.visualLineIndexForLogicalLine(500, 0))
  }

  @Test
  fun foldedLogicalLineGapsDoNotBreakVisualOrder() {
    val index = VisualLineIndex(snapshot(
      row(4, 0, 0f),
      row(4, 1, 20f),
      row(90, 0, 40f, folded = true),
      row(120, 0, 60f),
    ))

    assertEquals(4L, index.logicalLineAt(1))
    assertNull(index.visualLineRangeForLogicalLine(50))
    assertEquals(2, index.visualLineIndexForLogicalLine(90))
    assertEquals(120L, index.logicalLineSpans.last().logicalLine)
  }

  @Test
  fun emptySnapshotProducesEmptyIndex() {
    val index = VisualLineIndex(snapshot())
    assertEquals(0, index.visualLineCount)
    assertEquals(0, index.logicalLineCount)
    assertNull(index.visualLineAt(0))
    assertNull(index.spanForLogicalLine(0))
  }

  @Test
  fun indexDefensivelyCopiesSnapshotRowsAndRetainsVersion() {
    val rows = mutableListOf(row(1, 0, 0f))
    val source = snapshot(rows = rows, version = 7)
    val index = VisualLineIndex(source)

    rows.clear()

    assertEquals(DocumentVersion(7), index.documentVersion)
    assertEquals(1, index.visualLineCount)
    assertEquals(1L, index.logicalLineAt(0))
    assertTrue(index.visualLines.isNotEmpty())
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsLogicalLinesOutOfVisualOrder() {
    VisualLineIndex(snapshot(row(5, 0, 0f), row(4, 0, 20f)))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsFragmentGapsWithinLogicalLine() {
    VisualLineIndex(snapshot(row(5, 0, 0f), row(5, 2, 20f)))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsNonZeroFragmentAtNewLogicalLine() {
    VisualLineIndex(snapshot(row(5, 0, 0f), row(6, 1, 20f)))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsRowsWithInvalidGeometry() {
    VisualLineIndex(snapshot(row(5, 0, 0f, height = 0f)))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsMoreThanViewportBudget() {
    val rows = List(VisualLineIndex.MAX_VISUAL_LINES + 1) { index ->
      row(index.toLong(), 0, index * 20f)
    }
    VisualLineIndex(snapshot(rows = rows))
  }

  private fun snapshot(
    vararg rows: VisualLineLayout,
  ) = snapshot(rows = rows.toList())

  private fun snapshot(
    rows: List<VisualLineLayout>,
    version: Long = 1L,
  ) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(version),
    visibleRange = range(0, 10_000),
    visualLines = rows,
    contentWidthPx = 320f,
    contentHeightPx = 240f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun row(
    logicalLine: Long,
    fragment: Int,
    top: Float,
    height: Float = 20f,
    folded: Boolean = false,
  ) = VisualLineLayout(
    logicalLine = logicalLine,
    fragmentIndex = fragment,
    documentRange = range(0, 10),
    topPx = top,
    bottomPx = top + height,
    baselinePx = top + height * 0.8f,
    isFoldPlaceholder = folded,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
