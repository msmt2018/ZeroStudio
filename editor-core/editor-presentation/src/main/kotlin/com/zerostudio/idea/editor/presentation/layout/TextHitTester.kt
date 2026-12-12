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
    val lineRange = findVisualLineGroup(layout, yPx) ?: return null
    var nearest: TextCaretStopLayout? = null
    var nearestLineIndex = lineRange.first
    var nearestDistance = Float.POSITIVE_INFINITY
    for (lineIndex in lineRange) {
      val candidate = layout.visualLines[lineIndex].caretStops.minWithOrNull(
        compareBy<TextCaretStopLayout> { abs(xPx - it.xPx) }
          .thenBy { if (it.affinity == HitTestAffinity.AFTER) 0 else 1 },
      ) ?: continue
      val distance = abs(xPx - candidate.xPx)
      if (distance < nearestDistance ||
        (distance == nearestDistance &&
          candidate.affinity == HitTestAffinity.AFTER &&
          nearest?.affinity != HitTestAffinity.AFTER)) {
        nearest = candidate
        nearestLineIndex = lineIndex
        nearestDistance = distance
      }
    }
    val resolved = nearest ?: return null
    return EditorHitTestResult(
      offset = resolved.offset,
      affinity = resolved.affinity,
      visualLineIndex = nearestLineIndex,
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

  /**
   * Returns every fragment sharing one visual line box. No-wrap long logical lines are
   * represented by horizontally adjacent fragments with identical top/bottom geometry.
   */
  private fun findVisualLineGroup(
    layout: EditorLayoutSnapshot,
    yPx: Float,
  ): IntRange? {
    val lines = layout.visualLines
    if (lines.isEmpty()) return null

    // Find the first row whose bottom edge is below the pointer. Rows belonging to one
    // unwrapped logical line share the same vertical interval and are expanded as a group.
    var low = 0
    var high = lines.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (lines[middle].bottomPx <= yPx) low = middle + 1 else high = middle
    }

    val first = when {
      low < lines.size && yPx >= lines[low].topPx -> low
      yPx == lines.last().bottomPx -> {
        var index = lines.lastIndex
        while (index > 0 &&
          lines[index - 1].topPx == lines.last().topPx &&
          lines[index - 1].bottomPx == lines.last().bottomPx) {
          index--
        }
        return index..lines.lastIndex
      }
      else -> return null
    }
    val target = lines[first]
    var last = first
    while (last + 1 < lines.size &&
      lines[last + 1].topPx == target.topPx &&
      lines[last + 1].bottomPx == target.bottomPx) {
      last++
    }
    return first..last
  }
}
