package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.TextLayoutResult

/**
 * One soft-wrapped visual fragment of a bounded logical-line window.
 *
 * Document positions are absolute UTF-16 offsets. Pixel coordinates are
 * relative to the paragraph's drawing origin and are taken directly from the
 * Compose paragraph result that performed shaping and line breaking.
 */
data class WrappedVisualLine(
  val index: Int,
  val startUtf16: Long,
  val endUtf16: Long,
  val leftPx: Float,
  val rightPx: Float,
  val topPx: Float,
  val bottomPx: Float,
  val baselinePx: Float,
) {
  init {
    require(index >= 0)
    require(startUtf16 >= 0L && endUtf16 >= startUtf16)
    require(leftPx.isFinite() && rightPx.isFinite() && rightPx >= leftPx)
    require(topPx.isFinite() && bottomPx.isFinite() && bottomPx >= topPx)
    require(baselinePx.isFinite() && baselinePx in topPx..bottomPx)
  }

  fun containsOffset(offsetUtf16: Long, includeEnd: Boolean = false): Boolean =
    offsetUtf16 >= startUtf16 &&
      if (includeEnd) offsetUtf16 <= endUtf16 else offsetUtf16 < endUtf16
}

/**
 * Converts Compose's wrapped paragraph line table into absolute document
 * ranges without re-shaping text or materializing additional source buffers.
 *
 * Input is one already-bounded logical line segment. Explicit paragraph
 * separators are rejected because logical-line traversal and EOL ownership
 * belong to the document/window reader, not the soft-wrap engine.
 */
class LineWrapEngine(
  private val maxTextUnits: Int = DEFAULT_MAX_TEXT_UNITS,
  private val maxVisualLines: Int = DEFAULT_MAX_VISUAL_LINES,
) {
  init {
    require(maxTextUnits > 0)
    require(maxVisualLines > 0)
  }

  fun resolve(
    text: String,
    layout: TextLayoutResult,
    windowStartUtf16: Long = 0L,
  ): List<WrappedVisualLine> {
    require(windowStartUtf16 >= 0L)
    require(text.length <= maxTextUnits) {
      "Line wrapping is restricted to a bounded logical-line window"
    }
    require(text.none(::isParagraphSeparator)) {
      "LineWrapEngine accepts one logical line without paragraph separators"
    }
    require(text.isEmpty() ||
      (!Character.isLowSurrogate(text.first()) && !Character.isHighSurrogate(text.last()))) {
      "Line-wrap windows must not split a UTF-16 surrogate pair"
    }
    require(layout.layoutInput.text.text == text) {
      "TextLayoutResult must have been measured from the exact supplied text"
    }
    require(layout.lineCount in 1..maxVisualLines) {
      "Compose visual line count exceeds the configured layout budget"
    }

    val result = ArrayList<WrappedVisualLine>(layout.lineCount)
    var expectedStart = 0
    for (lineIndex in 0 until layout.lineCount) {
      val localStart = layout.getLineStart(lineIndex)
      val localEnd = layout.getLineEnd(lineIndex, visibleEnd = false)
      require(localStart == expectedStart) {
        "Compose visual line ranges are not contiguous"
      }
      require(localStart in 0..text.length && localEnd in localStart..text.length) {
        "Compose returned a visual line outside the measured text window"
      }

      val top = layout.getLineTop(lineIndex)
      val bottom = layout.getLineBottom(lineIndex)
      val baseline = layout.getLineBaseline(lineIndex)
      result += WrappedVisualLine(
        index = lineIndex,
        startUtf16 = Math.addExact(windowStartUtf16, localStart.toLong()),
        endUtf16 = Math.addExact(windowStartUtf16, localEnd.toLong()),
        leftPx = layout.getLineLeft(lineIndex),
        rightPx = layout.getLineRight(lineIndex),
        topPx = top,
        bottomPx = bottom,
        baselinePx = baseline,
      )
      expectedStart = localEnd
    }
    check(expectedStart == text.length) {
      "Compose visual lines do not cover the complete measured logical line"
    }
    return result
  }

  private fun isParagraphSeparator(char: Char): Boolean =
    char == '\n' || char == '\r' || char == '\u2028' || char == '\u2029'

  companion object {
    const val DEFAULT_MAX_TEXT_UNITS = 16 * 1024
    const val DEFAULT_MAX_VISUAL_LINES = 4096
  }
}
