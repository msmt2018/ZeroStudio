package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import java.util.Collections

/**
 * Resolved direction of one contiguous logical run in a Compose-shaped line.
 */
enum class BidiRunDirection {
  LTR,
  RTL,
}

/**
 * A logical UTF-16 range and its resolved visual horizontal extent.
 *
 * Offsets are absolute within the editor's UTF-16 window coordinate space.
 * Pixel positions are relative to the measured paragraph's drawing origin.
 */
data class BidiRunGeometry(
  val startUtf16: Long,
  val endUtf16: Long,
  val direction: BidiRunDirection,
  val leftPx: Float,
  val rightPx: Float,
) {
  init {
    require(startUtf16 >= 0L && endUtf16 > startUtf16)
    require(leftPx.isFinite() && rightPx.isFinite() && rightPx >= leftPx)
  }
}

/**
 * Immutable logical and visual ordering of the directional runs in one line.
 */
class BidiResolution internal constructor(
  val paragraphDirection: BidiRunDirection,
  logicalRuns: List<BidiRunGeometry>,
  visualRuns: List<BidiRunGeometry>,
) {
  val logicalRuns: List<BidiRunGeometry> =
    Collections.unmodifiableList(ArrayList(logicalRuns))
  val visualRuns: List<BidiRunGeometry> =
    Collections.unmodifiableList(ArrayList(visualRuns))
}

/**
 * Extracts directional run geometry from the same Compose paragraph result
 * used for glyph shaping.
 *
 * Compose's paragraph implementation remains authoritative for the Unicode
 * Bidirectional Algorithm, font fallback, contextual shaping and ligatures.
 * This class only groups Unicode-scalar boundaries by Compose's resolved run
 * direction and maps run edges to measured horizontal positions. It never
 * shapes directional fragments independently.
 *
 * The input is one already-bounded, single-line UTF-16 window; this class
 * never reads the document or constructs a document-wide string.
 */
class BidiResolver(
  private val maxTextUnits: Int = DEFAULT_MAX_TEXT_UNITS,
) {
  init {
    require(maxTextUnits > 0)
  }

  fun resolve(
    text: String,
    layout: TextLayoutResult,
    windowStartUtf16: Long = 0L,
  ): BidiResolution {
    require(windowStartUtf16 >= 0L)
    require(text.length <= maxTextUnits) {
      "BiDi resolution is restricted to a bounded text window"
    }
    require(text.none(::isParagraphBreak)) {
      "BiDi resolution accepts one logical line without paragraph separators"
    }
    require(hasCompleteSurrogateBoundaries(text)) {
      "BiDi windows must not begin or end inside a UTF-16 surrogate pair"
    }
    require(layout.layoutInput.text.text == text) {
      "TextLayoutResult must have been measured from the exact supplied text"
    }
    require(layout.lineCount == 1) {
      "BiDi resolution requires a single Compose visual line"
    }

    val absoluteEnd = Math.addExact(windowStartUtf16, text.length.toLong())
    val paragraphDirection = layout.getParagraphDirection(0).toEditorDirection()
    if (text.isEmpty()) {
      return BidiResolution(paragraphDirection, emptyList(), emptyList())
    }
    val logicalRuns = ArrayList<BidiRunGeometry>()
    var runStart = 0
    var cursor = 0
    var activeDirection = layout.getBidiRunDirection(0).toEditorDirection()

    while (cursor < text.length) {
      val codePoint = text.codePointAt(cursor)
      val next = cursor + Character.charCount(codePoint)
      val direction = layout.getBidiRunDirection(cursor).toEditorDirection()

      if (direction != activeDirection) {
        logicalRuns += createGeometry(
          layout = layout,
          start = runStart,
          end = cursor,
          direction = activeDirection,
          paragraphDirection = paragraphDirection,
          windowStartUtf16 = windowStartUtf16,
        )
        runStart = cursor
        activeDirection = direction
      }
      cursor = next
    }

    logicalRuns += createGeometry(
      layout = layout,
      start = runStart,
      end = text.length,
      direction = activeDirection,
      paragraphDirection = paragraphDirection,
      windowStartUtf16 = windowStartUtf16,
    )

    check(logicalRuns.first().startUtf16 == windowStartUtf16)
    check(logicalRuns.last().endUtf16 == absoluteEnd)
    val visualRuns = logicalRuns.sortedWith(
      compareBy<BidiRunGeometry> { it.leftPx }.thenBy { it.rightPx },
    )
    return BidiResolution(paragraphDirection, logicalRuns, visualRuns)
  }

  private fun createGeometry(
    layout: TextLayoutResult,
    start: Int,
    end: Int,
    direction: BidiRunDirection,
    paragraphDirection: BidiRunDirection,
    windowStartUtf16: Long,
  ): BidiRunGeometry {
    require(start >= 0 && end > start)

    // getHorizontalPosition is measured from the paragraph's leading edge.
    // For RTL paragraphs that leading edge is the right edge, and Compose
    // returns negative distances from it.
    val origin = when (paragraphDirection) {
      BidiRunDirection.LTR -> layout.getLineLeft(0)
      BidiRunDirection.RTL -> layout.getLineRight(0)
    }
    val usePrimaryDirection = direction == paragraphDirection
    val startX = origin + layout.getHorizontalPosition(start, usePrimaryDirection)
    val endX = origin + layout.getHorizontalPosition(end, usePrimaryDirection)
    require(startX.isFinite() && endX.isFinite()) {
      "Compose returned non-finite BiDi run geometry"
    }

    return BidiRunGeometry(
      startUtf16 = Math.addExact(windowStartUtf16, start.toLong()),
      endUtf16 = Math.addExact(windowStartUtf16, end.toLong()),
      direction = direction,
      leftPx = minOf(startX, endX),
      rightPx = maxOf(startX, endX),
    )
  }

  private fun isParagraphBreak(char: Char): Boolean =
    char == '\n' || char == '\r' || char == '\u2028' || char == '\u2029'

  private fun hasCompleteSurrogateBoundaries(text: String): Boolean =
    text.isEmpty() ||
      (!Character.isLowSurrogate(text.first()) && !Character.isHighSurrogate(text.last()))

  private fun ResolvedTextDirection.toEditorDirection(): BidiRunDirection =
    when (this) {
      ResolvedTextDirection.Ltr -> BidiRunDirection.LTR
      ResolvedTextDirection.Rtl -> BidiRunDirection.RTL
    }

  companion object {
    const val DEFAULT_MAX_TEXT_UNITS = 16 * 1024
  }
}
