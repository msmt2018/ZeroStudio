package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VisibleRangeCalculatorTest {
  private fun layout() = EditorLayoutSnapshot(
    documentId = DocumentId("visible-range-test"),
    documentVersion = DocumentVersion(7),
    visibleRange = TextRange(TextOffset(0), TextOffset(30)),
    visualLines = listOf(
      VisualLineLayout(0, 0, TextRange(TextOffset(0), TextOffset(10)), 0f, 10f, 8f),
      VisualLineLayout(1, 0, TextRange(TextOffset(10), TextOffset(20)), 10f, 20f, 18f),
      VisualLineLayout(2, 0, TextRange(TextOffset(20), TextOffset(30)), 20f, 30f, 28f),
    ),
    contentWidthPx = 80f,
    contentHeightPx = 30f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  @Test fun intersectsRowsAndProducesHalfOpenByteRange() {
    val result = VisibleRangeCalculator().calculate(layout(), 9f, 21f)
    assertEquals(TextRange(TextOffset(0), TextOffset(30)), result.documentRange)
    assertEquals(0L, result.firstVisualLineIndex)
    assertEquals(3L, result.lastVisualLineIndex)
  }

  @Test fun emptyViewportIntersectionProducesEmptyRange() {
    val result = VisibleRangeCalculator().calculate(layout(), 31f, 40f)
    assertNull(result.documentRange)
    assertEquals(result.firstVisualLineIndex, result.lastVisibleVisualLine)
  }

  @Test fun rejectsInvertedViewportBounds() {
    try {
      VisibleRangeCalculator().calculate(layout(), 10f, 5f)
      throw AssertionError("Expected invalid viewport bounds to be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
