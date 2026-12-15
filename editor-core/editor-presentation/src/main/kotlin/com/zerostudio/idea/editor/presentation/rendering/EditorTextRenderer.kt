package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.geometry.Offset

/**
 * Compose-native glyph renderer for the visible text runs in an [EditorDrawFrame].
 *
 * Layout/shaping is delegated to Compose's TextMeasurer (Android paragraph
 * implementation), while document slicing and visual-line positioning remain
 * responsibilities of the layout engine. No whole-document text is retained.
 */
class EditorTextRenderer(
  private val layoutCache: EditorTextLayoutCache = EditorTextLayoutCache(),
  private val fontMetricsCache: FontMetricsCache = FontMetricsCache(),
) {
  fun clearLayoutCache() = layoutCache.clear()

  fun layoutCacheStatistics(): EditorTextLayoutCacheStatistics = layoutCache.statistics()

  fun measureFontMetrics(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    density: androidx.compose.ui.unit.Density,
    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
  ): EditorFontMetrics = fontMetricsCache.measure(textMeasurer, style, density, layoutDirection)

  fun clearFontMetricsCache() = fontMetricsCache.clear()

  fun fontMetricsCacheStatistics(): FontMetricsCacheStatistics = fontMetricsCache.statistics()

  fun DrawScope.draw(frame: EditorDrawFrame, textMeasurer: TextMeasurer) {
    val clipRight = frame.viewportWidthPx.coerceAtMost(size.width)
    val clipBottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (clipRight <= 0f || clipBottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = clipRight, bottom = clipBottom) {
      frame.lines.forEach { line ->
        line.textRuns.forEach runLoop@ { run ->
          if (run.text.isEmpty() || run.xPx >= clipRight) return@runLoop
          val maxWidthPx = (minOf(run.rightPx, clipRight) - run.xPx).coerceAtLeast(0f)
          if (maxWidthPx <= 0f) return@runLoop

          val style = TextStyle(
            color = Color(run.colorArgb),
            fontSize = (run.fontSizePx / (density * fontScale)).sp,
            fontWeight = FontWeight(run.fontWeight),
            letterSpacing = (run.letterSpacingPx / (density * fontScale)).sp,
            textDirection = when (run.textDirection) {
              EditorDrawTextDirection.LTR -> TextDirection.Ltr
              EditorDrawTextDirection.RTL -> TextDirection.Rtl
            },
          )
          val layout = layoutCache.measure(
            textMeasurer = textMeasurer,
            text = run.text,
            style = style,
            maxWidthPx = maxWidthPx,
          )
          drawText(
            textLayoutResult = layout,
            topLeft = Offset(run.xPx, run.baselinePx - layout.firstBaseline),
          )
        }
      }
    }
  }
}


/**
 * Frame compositor used by the native Compose editor surface. It establishes
 * deterministic layer order for the complete visible frame: backgrounds,
 * indent guides, gutter, glyphs, whitespace, decorations, inline widgets,
 * carets and the pre-aggregated error stripe.
 */
class EditorSurfaceRenderer(
  private val textRenderer: EditorTextRenderer = EditorTextRenderer(),
  private val gutterRenderer: EditorGutterRenderer = EditorGutterRenderer(),
  private val selectionRenderer: EditorSelectionRenderer = EditorSelectionRenderer(),
  private val decorationRenderer: EditorDecorationRenderer = EditorDecorationRenderer(),
  private val whitespaceRenderer: EditorWhitespaceRenderer = EditorWhitespaceRenderer(),
  private val inlineWidgetRenderer: EditorInlineWidgetRenderer = EditorInlineWidgetRenderer(),
  private val errorStripeRenderer: EditorErrorStripeRenderer = EditorErrorStripeRenderer(),
) {
  fun clearTextLayoutCache() = textRenderer.clearLayoutCache()

  fun textLayoutCacheStatistics(): EditorTextLayoutCacheStatistics =
    textRenderer.layoutCacheStatistics()

  fun measureFontMetrics(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    density: androidx.compose.ui.unit.Density,
    layoutDirection: androidx.compose.ui.unit.LayoutDirection,
  ): EditorFontMetrics = textRenderer.measureFontMetrics(textMeasurer, style, density, layoutDirection)

  fun clearFontMetricsCache() = textRenderer.clearFontMetricsCache()

  fun fontMetricsCacheStatistics(): FontMetricsCacheStatistics =
    textRenderer.fontMetricsCacheStatistics()

  fun DrawScope.draw(frame: EditorDrawFrame, textMeasurer: TextMeasurer) {
    val clipRight = frame.viewportWidthPx.coerceAtMost(size.width)
    val clipBottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (clipRight <= 0f || clipBottom <= 0f) return

    clipRect(left = 0f, top = 0f, right = clipRight, bottom = clipBottom) {
      drawRect(
        color = Color(frame.backgroundArgb),
        topLeft = Offset.Zero,
        size = Size(clipRight, clipBottom),
      )
      with(selectionRenderer) { drawSelectionBackgrounds(frame) }
      with(decorationRenderer) { drawBackgrounds(frame) }
      with(whitespaceRenderer) { drawIndentGuides(frame) }
      with(gutterRenderer) { draw(frame, textMeasurer) }
      with(textRenderer) { draw(frame, textMeasurer) }
      with(whitespaceRenderer) { drawWhitespaceMarks(frame) }
      with(decorationRenderer) { drawForegrounds(frame) }
      with(inlineWidgetRenderer) { draw(frame, textMeasurer) }
      with(selectionRenderer) { drawCarets(frame) }
      with(errorStripeRenderer) { draw(frame) }
    }
  }
}
