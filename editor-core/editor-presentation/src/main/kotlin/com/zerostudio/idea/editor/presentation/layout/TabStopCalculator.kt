package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextOverflow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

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

/**
 * Immutable display-column checkpoints for one bounded logical-line window.
 *
 * A column exists only at a grapheme boundary. UTF-16 positions inside a
 * surrogate pair or a multi-code-point grapheme are deliberately rejected.
 * Tab columns are advanced using [TabStopCalculator], while ordinary
 * grapheme advances are derived from the active Compose paragraph's measured
 * caret geometry relative to its measured space advance.
 */
class MeasuredDisplayColumnIndex internal constructor(
  private val sourceText: String,
  private val columnsAtBoundary: IntArray,
) {
  init {
    require(columnsAtBoundary.size == sourceText.length + 1)
  }

  val textLengthUtf16: Int get() = sourceText.length

  /** Returns the measured logical display column at a source-local UTF-16 boundary. */
  fun columnAt(sourceOffsetUtf16: Int): Int {
    require(sourceOffsetUtf16 in columnsAtBoundary.indices)
    val column = columnsAtBoundary[sourceOffsetUtf16]
    require(column >= 0) {
      "Display columns are available only at grapheme boundaries"
    }
    return column
  }

  /** Returns the exact expansion for a source tab at [sourceOffsetUtf16]. */
  fun spacesAtTab(sourceOffsetUtf16: Int): Int {
    require(sourceOffsetUtf16 in sourceText.indices && sourceText[sourceOffsetUtf16] == '\t')
    val before = columnAt(sourceOffsetUtf16)
    val after = columnAt(sourceOffsetUtf16 + 1)
    val spaces = Math.subtractExact(after, before)
    require(spaces in 1..TabExpansionMap.MAX_SPACES_PER_TAB)
    return spaces
  }

  /**
   * Returns the explicit expansion table for tabs in a half-open source range.
   * Keys are local to [sourceText], matching [TabExpansionMap.create].
   */
  fun tabExpansions(
    startOffsetUtf16: Int = 0,
    endOffsetUtf16: Int = sourceText.length,
  ): Map<Int, Int> {
    require(startOffsetUtf16 in 0..sourceText.length)
    require(endOffsetUtf16 in startOffsetUtf16..sourceText.length)
    require(columnAt(startOffsetUtf16) >= 0)
    require(columnAt(endOffsetUtf16) >= 0)
    val result = LinkedHashMap<Int, Int>()
    var offset = startOffsetUtf16
    while (offset < endOffsetUtf16) {
      if (sourceText[offset] == '\t') {
        result[offset] = spacesAtTab(offset)
      }
      offset++
    }
    return result
  }
}

/**
 * Resolves display columns from actual Compose shaping metrics for one bounded
 * logical-line window. It never applies Unicode East-Asian-width tables or
 * code-point-count heuristics.
 *
 * Runs between tabs are measured as paragraphs so kerning, ligatures, font
 * fallback and BiDi shaping remain delegated to Compose. Grapheme caret
 * advances are quantized against the measured space advance; zero-advance
 * graphemes consume zero columns and non-zero graphemes consume at least one.
 * Long runs are split only at grapheme boundaries into bounded measurement
 * windows. The returned index contains integer checkpoints, not retained
 * Compose layout objects or source-document ownership.
 */
class MeasuredDisplayColumnResolver(
  private val tabStopCalculator: TabStopCalculator = TabStopCalculator(),
  private val maxWindowUtf16Units: Int = MAX_WINDOW_UTF16_UNITS,
  private val maxMeasureUtf16Units: Int = MAX_MEASURE_UTF16_UNITS,
) {
  init {
    require(maxWindowUtf16Units in 1..GraphemeLayoutIndex.MAX_WINDOW_UTF16_UNITS)
    require(maxMeasureUtf16Units in 1..GlyphRunShaper.MAX_TEXT_UNITS)
    require(maxMeasureUtf16Units <= maxWindowUtf16Units)
  }

  fun resolve(
    text: String,
    textMeasurer: TextMeasurer,
    style: TextStyle,
    initialDisplayColumn: Int = 0,
  ): MeasuredDisplayColumnIndex {
    require(initialDisplayColumn >= 0)
    require(text.length <= maxWindowUtf16Units) {
      "Display-column resolution is restricted to a bounded logical-line window"
    }
    require(text.none(::isParagraphSeparator)) {
      "Display-column resolution accepts one logical line without paragraph separators"
    }

    val graphemes = GraphemeLayoutIndex(0L, text)
    val columns = IntArray(text.length + 1) { INVALID_COLUMN }
    val spaceLayout = measure(textMeasurer, " ", style)
    val spaceAdvance = abs(
      spaceLayout.getHorizontalPosition(1, true) -
        spaceLayout.getHorizontalPosition(0, true),
    )
    require(spaceAdvance.isFinite() && spaceAdvance > 0f) {
      "The active font must provide a measurable positive space advance"
    }

    var displayColumn = initialDisplayColumn
    var cursor = 0
    columns[0] = displayColumn
    while (cursor < text.length) {
      if (text[cursor] == '\t') {
        val spaces = tabStopCalculator.spacesToNextStop(displayColumn)
        displayColumn = Math.addExact(displayColumn, spaces)
        columns[cursor] = columns[cursor].takeIf { it >= 0 } ?: displayColumn - spaces
        columns[cursor + 1] = displayColumn
        cursor++
        continue
      }

      var runEnd = cursor
      while (runEnd < text.length && text[runEnd] != '\t') runEnd++
      var chunkStart = cursor
      while (chunkStart < runEnd) {
        val targetEnd = minOf(runEnd, chunkStart + maxMeasureUtf16Units)
        var chunkEnd = graphemes.floorBoundary(targetEnd.toLong()).toInt()
        if (chunkEnd <= chunkStart) {
          chunkEnd = graphemes.nextBoundary(chunkStart.toLong()).toInt()
        }
        chunkEnd = minOf(chunkEnd, runEnd)
        require(chunkEnd > chunkStart) {
          "Unable to advance display-column measurement at a grapheme boundary"
        }
        require(chunkEnd - chunkStart <= maxMeasureUtf16Units) {
          "A single grapheme cluster exceeds the bounded Compose measurement window"
        }

        val chunk = text.substring(chunkStart, chunkEnd)
        val layout = measure(textMeasurer, chunk, style)
        var localStart = 0
        while (localStart < chunk.length) {
          val absoluteStart = chunkStart + localStart
          val absoluteEnd = graphemes.nextBoundary(absoluteStart.toLong()).toInt()
          require(absoluteEnd <= chunkEnd) {
            "A measured shaping window split a grapheme cluster"
          }
          val localEnd = absoluteEnd - chunkStart
          val startX = layout.getHorizontalPosition(localStart, true)
          val endX = layout.getHorizontalPosition(localEnd, true)
          val advancePx = abs(endX - startX)
          require(advancePx.isFinite()) {
            "Compose returned non-finite grapheme caret geometry"
          }
          val columnsForGrapheme = if (advancePx <= MIN_VISIBLE_ADVANCE_PX) {
            0
          } else {
            (advancePx.toDouble() / spaceAdvance.toDouble()).roundToInt().coerceAtLeast(1)
          }
          columns[absoluteStart] = displayColumn
          displayColumn = Math.addExact(displayColumn, columnsForGrapheme)
          columns[absoluteEnd] = displayColumn
          localStart = localEnd
        }
        chunkStart = chunkEnd
      }
      cursor = runEnd
    }

    if (text.isEmpty()) columns[0] = initialDisplayColumn
    return MeasuredDisplayColumnIndex(text, columns)
  }

  private fun measure(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle,
  ) = textMeasurer.measure(
    text = AnnotatedString(text),
    style = style,
    overflow = TextOverflow.Clip,
    softWrap = false,
    maxLines = 1,
    constraints = Constraints(maxWidth = Int.MAX_VALUE),
  )

  private fun isParagraphSeparator(char: Char): Boolean =
    char == '\n' || char == '\r' || char == '\u2028' || char == '\u2029'

  companion object {
    const val MAX_WINDOW_UTF16_UNITS = GraphemeLayoutIndex.MAX_WINDOW_UTF16_UNITS
    const val MAX_MEASURE_UTF16_UNITS = GlyphRunShaper.MAX_TEXT_UNITS
    private const val INVALID_COLUMN = -1
    private const val MIN_VISIBLE_ADVANCE_PX = 0.01f
  }
}
