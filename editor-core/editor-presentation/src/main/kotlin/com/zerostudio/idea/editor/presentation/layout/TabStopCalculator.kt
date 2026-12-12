package com.zerostudio.idea.editor.presentation.layout

import kotlin.math.floor

/**
 * A resolved tab stop in the logical display-column coordinate space.
 *
 * [column] is zero-based and [xPx] is measured from the caller's line origin.
 * The calculator never guesses character widths: the caller supplies the
 * current display column and the measured advance of one space glyph.
 */
data class TabStopPosition(
  val column: Int,
  val xPx: Float,
  val advancePx: Float,
) {
  init {
    require(column > 0)
    require(xPx.isFinite())
    require(advancePx.isFinite() && advancePx > 0f)
  }
}

/**
 * Resolves editor tab expansion using configurable display-column stops.
 *
 * Display columns must be produced by the layout/grapheme layer; this class
 * deliberately does not approximate East Asian, combining or emoji widths.
 * Pixel geometry is derived from the active font's measured space advance.
 */
class TabStopCalculator(
  val tabWidthColumns: Int = DEFAULT_TAB_WIDTH_COLUMNS,
) {
  init {
    require(tabWidthColumns in 1..MAX_TAB_WIDTH_COLUMNS)
  }

  /**
   * Returns the number of literal spaces required to reach the next logical
   * tab column. [currentColumn] must come from the caller's display-column
   * model; this method intentionally performs no Unicode-width estimation.
   */
  fun spacesToNextStop(currentColumn: Int): Int {
    require(currentColumn >= 0)
    val width = tabWidthColumns.toLong()
    val nextColumn = Math.multiplyExact(
      Math.addExact(currentColumn.toLong() / width, 1L),
      width,
    )
    require(nextColumn <= Int.MAX_VALUE.toLong()) {
      "Next tab stop exceeds the supported display-column range"
    }
    return Math.subtractExact(nextColumn, currentColumn.toLong()).toInt()
  }

  /**
   * Returns the next strictly-greater tab stop after [currentColumn].
   *
   * A cursor already on a tab stop advances to the following stop. The
   * calculation uses Long intermediates so a large document column cannot
   * overflow during rounding to the next tab boundary.
   */
  fun nextStop(
    currentColumn: Int,
    currentXPx: Float,
    lineOriginXPx: Float,
    spaceAdvancePx: Float,
  ): TabStopPosition {
    require(currentColumn >= 0)
    require(currentXPx.isFinite() && lineOriginXPx.isFinite())
    require(spaceAdvancePx.isFinite() && spaceAdvancePx > 0f)

    val width = tabWidthColumns.toLong()
    val nextColumn = Math.multiplyExact(
      Math.addExact(currentColumn.toLong() / width, 1L),
      width,
    )
    require(nextColumn <= Int.MAX_VALUE.toLong()) {
      "Next tab stop exceeds the supported display-column range"
    }

    val nextX = lineOriginXPx.toDouble() +
      nextColumn.toDouble() * spaceAdvancePx.toDouble()
    val advancePx = nextX - currentXPx.toDouble()
    require(advancePx.isFinite() && advancePx > 0.0 &&
      nextX.isFinite() && nextX <= Float.MAX_VALUE.toDouble() &&
      nextX >= -Float.MAX_VALUE.toDouble() && advancePx <= Float.MAX_VALUE.toDouble()) {
      "Current x/column inputs do not resolve to a representable next tab stop"
    }

    return TabStopPosition(
      column = nextColumn.toInt(),
      xPx = nextX.toFloat(),
      advancePx = advancePx.toFloat(),
    )
  }

  /**
   * Resolves a display column from measured x geometry. This is intended for
   * hit-testing only; callers should prefer the paragraph's caret positions
   * when available because proportional fonts do not have uniform advances.
   */
  fun approximateColumnAt(
    xPx: Float,
    lineOriginXPx: Float,
    spaceAdvancePx: Float,
  ): Int {
    require(xPx.isFinite() && lineOriginXPx.isFinite())
    require(spaceAdvancePx.isFinite() && spaceAdvancePx > 0f)
    val columns = floor(
      ((xPx.toDouble() - lineOriginXPx.toDouble()) / spaceAdvancePx.toDouble()).coerceAtLeast(0.0),
    )
    require(columns <= Int.MAX_VALUE.toDouble()) {
      "Resolved display column exceeds the supported range"
    }
    return columns.toInt()
  }

  companion object {
    const val DEFAULT_TAB_WIDTH_COLUMNS = 4
    const val MAX_TAB_WIDTH_COLUMNS = 32
  }
}
