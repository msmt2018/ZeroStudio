package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import com.zerostudio.idea.editor.presentation.rendering.EditorTextLayoutCache
import com.zerostudio.idea.editor.presentation.rendering.EditorTextLayoutCacheStatistics

/**
 * A single bounded line segment after Compose paragraph shaping and BiDi
 * geometry extraction.
 *
 * [layoutResult] is the authoritative shaped paragraph. The directional run
 * list is metadata over that paragraph, not a set of independently shaped
 * fragments. The retained source is restricted to [GlyphRunShaper.MAX_TEXT_UNITS].
 */
class ShapedGlyphLine internal constructor(
  val text: String,
  val windowStartUtf16: Long,
  val layoutResult: TextLayoutResult,
  val bidi: BidiResolution,
) {
  val windowEndUtf16: Long = Math.addExact(windowStartUtf16, text.length.toLong())

  init {
    require(windowStartUtf16 >= 0L)
    require(layoutResult.layoutInput.text.text == text)
    require(layoutResult.lineCount == 1)
    if (text.isEmpty()) {
      require(bidi.logicalRuns.isEmpty() && bidi.visualRuns.isEmpty())
    } else {
      require(bidi.logicalRuns.firstOrNull()?.startUtf16 == windowStartUtf16)
      require(bidi.logicalRuns.lastOrNull()?.endUtf16 == windowEndUtf16)
    }
  }
}

/**
 * Production shaping boundary for visible editor line segments.
 *
 * All glyph shaping, ligature formation, font fallback and paragraph BiDi
 * resolution are delegated to Compose's TextMeasurer in one measurement call.
 * The class intentionally does not measure individual directional runs: doing
 * so would break contextual shaping across run boundaries (notably Arabic).
 */
class GlyphRunShaper(
  private val layoutCache: EditorTextLayoutCache = EditorTextLayoutCache(),
  private val bidiResolver: BidiResolver = BidiResolver(),
  private val maxTextUnits: Int = MAX_TEXT_UNITS,
) {
  init {
    require(maxTextUnits in 1..MAX_TEXT_UNITS)
  }

  fun shape(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidthPx: Float,
    windowStartUtf16: Long = 0L,
  ): ShapedGlyphLine {
    require(windowStartUtf16 >= 0L)
    require(text.length <= maxTextUnits) {
      "Glyph shaping is restricted to a bounded visible line segment"
    }
    require(text.none { it == '\n' || it == '\r' || it == '\u2028' || it == '\u2029' }) {
      "GlyphRunShaper accepts one logical line segment without paragraph separators"
    }
    require(
      text.isEmpty() ||
        (!Character.isLowSurrogate(text.first()) && !Character.isHighSurrogate(text.last())),
    ) {
      "Glyph segments must not begin or end inside a UTF-16 surrogate pair"
    }
    require(maxWidthPx.isFinite() && maxWidthPx > 0f && maxWidthPx < Int.MAX_VALUE.toFloat())
    Math.addExact(windowStartUtf16, text.length.toLong())

    val layout = layoutCache.measure(
      textMeasurer = textMeasurer,
      text = text,
      style = style,
      maxWidthPx = maxWidthPx,
    )
    require(layout.lineCount == 1) {
      "Compose must return exactly one visual line for a shaped segment"
    }
    val bidi = bidiResolver.resolve(
      text = text,
      layout = layout,
      windowStartUtf16 = windowStartUtf16,
    )
    return ShapedGlyphLine(
      text = text,
      windowStartUtf16 = windowStartUtf16,
      layoutResult = layout,
      bidi = bidi,
    )
  }

  fun clearCache() = layoutCache.clear()

  fun cacheStatistics(): EditorTextLayoutCacheStatistics = layoutCache.statistics()

  companion object {
    const val MAX_TEXT_UNITS = 16 * 1024
  }
}
