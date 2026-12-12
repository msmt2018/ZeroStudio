package com.zerostudio.idea.editor.presentation.layout

/**
 * Places bounded no-wrap shaping fragments on one continuous logical visual line.
 *
 * Every placement is anchored by the measured paragraph positions of the segment's
 * non-overlapping core boundaries. Context overlap is therefore excluded from accumulated
 * advance: the next core start is aligned to the previous core end instead of adding the
 * measured width of an overlapping context window.
 *
 * The final normalization shifts the complete logical line so its measured horizontal
 * extent begins at x=0. This supports both LTR and RTL paragraph progression without
 * assuming that logical offsets always increase toward the right.
 */
class NoWrapFragmentPositioner {
  private var logicalCursorPx: Double? = null
  private var minXpx: Double = Double.POSITIVE_INFINITY
  private var maxXpx: Double = Double.NEGATIVE_INFINITY

  /**
   * Returns the horizontal translation for the current segment's paragraph-local geometry.
   *
   * [coreStartXpx] and [coreEndXpx] must be measured from the same segment TextLayoutResult
   * using its primary paragraph direction. The first segment retains its measured origin;
   * each subsequent segment starts exactly at the previous segment's translated core end.
   */
  fun place(coreStartXpx: Float, coreEndXpx: Float): Float {
    require(coreStartXpx.isFinite() && coreEndXpx.isFinite()) {
      "No-wrap fragment boundaries must be finite Compose measurements"
    }
    val start = coreStartXpx.toDouble()
    val end = coreEndXpx.toDouble()
    val translation = (logicalCursorPx?.minus(start) ?: 0.0)
    val placedStart = start + translation
    val placedEnd = end + translation
    require(translation.isFinite() && placedStart.isFinite() && placedEnd.isFinite() &&
      translation in -Float.MAX_VALUE.toDouble()..Float.MAX_VALUE.toDouble() &&
      placedStart in -Float.MAX_VALUE.toDouble()..Float.MAX_VALUE.toDouble() &&
      placedEnd in -Float.MAX_VALUE.toDouble()..Float.MAX_VALUE.toDouble()) {
      "No-wrap fragment placement exceeds the supported pixel range"
    }

    minXpx = minOf(minXpx, placedStart, placedEnd)
    maxXpx = maxOf(maxXpx, placedStart, placedEnd)
    logicalCursorPx = placedEnd
    return translation.toFloat()
  }

  /**
   * Includes the exact measured visual extent of a core-owned directional run.
   *
   * Run boundaries are clipped to the segment core by the caller before inclusion, so
   * overlapping shaping context cannot inflate the final logical-line width.
   */
  fun includeVisualExtent(leftPx: Float, rightPx: Float) {
    require(leftPx.isFinite() && rightPx.isFinite() && rightPx >= leftPx) {
      "Measured visual-run extent must be finite and ordered"
    }
    minXpx = minOf(minXpx, leftPx.toDouble())
    maxXpx = maxOf(maxXpx, rightPx.toDouble())
  }

  /** Translation applied once after all visible fragments have been placed. */
  val normalizationOffsetPx: Float
    get() {
      if (!minXpx.isFinite()) return 0f
      val value = -minXpx
      require(value in -Float.MAX_VALUE.toDouble()..Float.MAX_VALUE.toDouble())
      return value.toFloat()
    }

  /** Measured horizontal extent of the logical line, excluding context overlap. */
  val contentWidthPx: Float
    get() {
      if (!minXpx.isFinite() || !maxXpx.isFinite()) return 0f
      val width = maxXpx - minXpx
      require(width.isFinite() && width <= Float.MAX_VALUE.toDouble()) {
        "No-wrap logical line width exceeds the supported pixel range"
      }
      return width.toFloat()
    }
}
