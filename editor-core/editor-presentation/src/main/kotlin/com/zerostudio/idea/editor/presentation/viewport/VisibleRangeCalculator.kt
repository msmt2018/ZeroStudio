package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

/** Visible document and visual-row interval for one viewport rectangle. */
data class VisibleRange(
  val documentRange: TextRange?,
  val firstVisualLineIndex: Long,
  val lastVisualLineIndex: Long,
) {
  init {
    require(firstVisualLineIndex >= 0L)
    require(lastVisualLineIndex >= firstVisualLineIndex)
    require((documentRange == null) == (firstVisualLineIndex == lastVisualLineIndex))
  }
}

/**
 * Calculates the visible range from already measured visual rows. The input geometry is
 * layout-space; the caller applies scroll transforms before invoking this calculator.
 */
class VisibleRangeCalculator {
  fun calculate(
    layout: EditorLayoutSnapshot,
    viewportTopPx: Float,
    viewportBottomPx: Float,
  ): VisibleRange {
    require(viewportTopPx.isFinite() && viewportBottomPx.isFinite())
    require(viewportTopPx <= viewportBottomPx)

    var first = -1
    var last = -1
    var startByte = Long.MAX_VALUE
    var endByte = Long.MIN_VALUE

    layout.visualLines.forEachIndexed { index, row ->
      if (row.bottomPx > viewportTopPx && row.topPx < viewportBottomPx) {
        if (first < 0) first = index
        last = index + 1
        startByte = minOf(startByte, row.documentRange.start.byteOffset)
        endByte = maxOf(endByte, row.documentRange.end.byteOffset)
      }
    }

    if (first < 0) {
      val insertion = layout.visualLines.indexOfFirst { it.topPx >= viewportBottomPx }
        .takeIf { it >= 0 } ?: layout.visualLines.size
      return VisibleRange(null, insertion.toLong(), insertion.toLong())
    }

    return VisibleRange(
      documentRange = TextRange(TextOffset(startByte), TextOffset(endByte)),
      firstVisualLineIndex = first.toLong(),
      lastVisualLineIndex = last.toLong(),
    )
  }
}
