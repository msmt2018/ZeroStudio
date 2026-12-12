package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorHitTestResult
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.model.TextOffset
import kotlin.math.abs

/**
 * Resolves pointer coordinates against immutable visual-row caret geometry.
 *
 * Caret stops are produced by TextLayoutEngine from Compose's paragraph result at grapheme
 * boundaries. At BiDi boundaries, the same byte offset may intentionally have two distinct
 * visual positions and affinities. This component never estimates character widths or reads
 * document text.
 */
class TextHitTester {
  fun hitTest(
    layout: EditorLayoutSnapshot,
    xPx: Float,
    yPx: Float,
  ): EditorHitTestResult? {
    if (!xPx.isFinite() || !yPx.isFinite()) return null
    val lineIndex = findVisualLine(layout, yPx) ?: return null
    val stops = layout.visualLines[lineIndex].caretStops
    val nearest = stops.minWithOrNull(
      compareBy<TextCaretStopLayout> { abs(xPx - it.xPx) }
        .thenBy { if (it.affinity == HitTestAffinity.AFTER) 0 else 1 },
    ) ?: return null
    return EditorHitTestResult(
      offset = nearest.offset,
      affinity = nearest.affinity,
      visualLineIndex = lineIndex,
    )
  }

  /**
   * Returns the paragraph-measured caret x for [offset]. If a BiDi boundary has two positions,
   * AFTER is preferred deterministically; callers needing the alternate visual caret can inspect
   * the row's complete caretStops list.
   */
  fun horizontalPosition(
    layout: EditorLayoutSnapshot,
    offset: TextOffset,
  ): Float? {
    var fallback: Float? = null
    for (line in layout.visualLines) {
      val stops = line.caretStops
      stops.firstOrNull {
        it.offset.byteOffset == offset.byteOffset && it.affinity == HitTestAffinity.AFTER
      }?.let { return it.xPx }
      if (fallback == null) {
        fallback = stops.firstOrNull {
          it.offset.byteOffset == offset.byteOffset
        }?.xPx
      }
    }
    return fallback
  }

  private fun findVisualLine(
    layout: EditorLayoutSnapshot,
    yPx: Float,
  ): Int? {
    val lines = layout.visualLines
    var low = 0
    var high = lines.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      val line = lines[middle]
      when {
        yPx < line.topPx -> high = middle - 1
        yPx >= line.bottomPx -> low = middle + 1
        else -> return middle
      }
    }
    // Treat the final row's bottom edge as part of the final row, not as outside the viewport.
    val last = lines.lastOrNull() ?: return null
    return if (yPx == last.bottomPx) lines.lastIndex else null
  }
}
