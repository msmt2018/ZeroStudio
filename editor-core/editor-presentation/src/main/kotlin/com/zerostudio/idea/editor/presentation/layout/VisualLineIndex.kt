package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.Collections

/**
 * Immutable index over the visual rows of one [EditorLayoutSnapshot].
 *
 * The index preserves the snapshot's visual order and builds a compact
 * logical-line-to-row directory. It does not infer text positions, convert
 * UTF-8 byte offsets, or retain document text; those responsibilities remain
 * with the document coordinate bridge and layout engine.
 *
 * A viewport may begin in the middle of a wrapped logical line. Therefore the
 * first visible fragment index is not required to be zero. Subsequent
 * fragments of that logical line must be consecutive, and a new logical line
 * starts at fragment zero. Fold placeholders are represented by their
 * owning logical line and naturally create gaps in the logical-line sequence.
 */
class VisualLineIndex(snapshot: EditorLayoutSnapshot) {
  val documentVersion: DocumentVersion = snapshot.documentVersion
  val visualLines: List<VisualLineLayout> =
    Collections.unmodifiableList(ArrayList(snapshot.visualLines))
  val logicalLineSpans: List<LogicalLineVisualSpan>

  val visualLineCount: Int
    get() = visualLines.size

  val logicalLineCount: Int
    get() = logicalLineSpans.size

  init {
    require(visualLines.size <= MAX_VISUAL_LINES) {
      "Visible visual-line count exceeds the index budget"
    }

    val spans = ArrayList<LogicalLineVisualSpan>()
    var previous: VisualLineLayout? = null
    var groupStart = 0
    var groupLogicalLine = -1L
    var firstFragment = -1
    var expectedFragment = -1

    visualLines.forEachIndexed { index, line ->
      require(line.logicalLine >= 0L) { "Logical line must be non-negative" }
      require(line.fragmentIndex >= 0) { "Fragment index must be non-negative" }
      require(line.topPx.isFinite() && line.bottomPx.isFinite() && line.baselinePx.isFinite())
      require(line.topPx < line.bottomPx) { "Visual rows must have positive height" }
      require(line.baselinePx in line.topPx..line.bottomPx) {
        "Visual-row baseline must be inside its line box"
      }

      val prior = previous
      if (prior != null) {
        require(line.topPx >= prior.topPx) { "Visual rows must be ordered by vertical position" }
        require(line.logicalLine >= prior.logicalLine) {
          "Logical lines must be non-decreasing in visual order"
        }
      }

      if (index == 0 || line.logicalLine != groupLogicalLine) {
        if (index > 0) {
          spans += LogicalLineVisualSpan(
            logicalLine = groupLogicalLine,
            firstVisualLineIndex = groupStart,
            endVisualLineIndexExclusive = index,
            firstFragmentIndex = firstFragment,
            endFragmentIndexExclusive = expectedFragment,
          )
          require(line.fragmentIndex == 0) {
            "A new logical line must begin with fragment zero"
          }
        }
        groupStart = index
        groupLogicalLine = line.logicalLine
        firstFragment = line.fragmentIndex
        expectedFragment = Math.addExact(line.fragmentIndex, 1)
      } else {
        require(line.fragmentIndex == expectedFragment) {
          "Fragments of one logical line must be consecutive and ordered"
        }
        expectedFragment = Math.addExact(expectedFragment, 1)
      }
      previous = line
    }

    if (visualLines.isNotEmpty()) {
      spans += LogicalLineVisualSpan(
        logicalLine = groupLogicalLine,
        firstVisualLineIndex = groupStart,
        endVisualLineIndexExclusive = visualLines.size,
        firstFragmentIndex = firstFragment,
        endFragmentIndexExclusive = expectedFragment,
      )
    }
    logicalLineSpans = Collections.unmodifiableList(spans)
  }

  /** Returns the visual row at [visualLineIndex], or null when outside this viewport snapshot. */
  fun visualLineAt(visualLineIndex: Int): VisualLineLayout? =
    visualLines.getOrNull(visualLineIndex)

  /** Returns the logical line represented by a visual row, or null outside this snapshot. */
  fun logicalLineAt(visualLineIndex: Int): Long? =
    visualLines.getOrNull(visualLineIndex)?.logicalLine

  /**
   * Returns the half-open visual-row index interval for a visible logical line.
   * Hidden lines inside a folded region and lines outside this viewport return null.
   */
  fun visualLineRangeForLogicalLine(logicalLine: Long): IntRange? {
    val span = spanForLogicalLine(logicalLine) ?: return null
    return span.firstVisualLineIndex until span.endVisualLineIndexExclusive
  }

  /**
   * Resolves a visible logical line and its fragment number to a zero-based
   * visual-row index. A partially visible first logical line can have a
   * non-zero first fragment index.
   */
  fun visualLineIndexForLogicalLine(logicalLine: Long, fragmentIndex: Int = 0): Int? {
    if (fragmentIndex < 0) return null
    val span = spanForLogicalLine(logicalLine) ?: return null
    if (fragmentIndex !in span.firstFragmentIndex until span.endFragmentIndexExclusive) return null
    return span.firstVisualLineIndex + (fragmentIndex - span.firstFragmentIndex)
  }

  /** Returns the visible logical-line span, or null when the line is not represented. */
  fun spanForLogicalLine(logicalLine: Long): LogicalLineVisualSpan? {
    var low = 0
    var high = logicalLineSpans.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      val candidate = logicalLineSpans[middle]
      when {
        candidate.logicalLine < logicalLine -> low = middle + 1
        candidate.logicalLine > logicalLine -> high = middle - 1
        else -> return candidate
      }
    }
    return null
  }

  companion object {
    /** A viewport index is deliberately bounded; it is not a whole-document line index. */
    const val MAX_VISUAL_LINES = 8 * 1024
  }
}

/** Consecutive visual fragments belonging to one logical line in a viewport snapshot. */
data class LogicalLineVisualSpan(
  val logicalLine: Long,
  val firstVisualLineIndex: Int,
  val endVisualLineIndexExclusive: Int,
  val firstFragmentIndex: Int,
  val endFragmentIndexExclusive: Int,
) {
  init {
    require(logicalLine >= 0L)
    require(firstVisualLineIndex >= 0 && endVisualLineIndexExclusive > firstVisualLineIndex)
    require(firstFragmentIndex >= 0 && endFragmentIndexExclusive > firstFragmentIndex)
    require(endVisualLineIndexExclusive - firstVisualLineIndex ==
      endFragmentIndexExclusive - firstFragmentIndex)
  }

  val visualLineCount: Int
    get() = endVisualLineIndexExclusive - firstVisualLineIndex
}
