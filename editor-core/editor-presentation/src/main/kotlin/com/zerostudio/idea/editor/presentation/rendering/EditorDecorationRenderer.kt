package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlin.math.ceil
import kotlin.math.min

/**
 * Paints version-checked editor decorations from layout-resolved visual fragments.
 *
 * The renderer never maps document offsets to pixels: that mapping belongs to
 * the layout pipeline. Backgrounds are painted before glyphs and foreground
 * marks after glyphs so diagnostics/search/diff do not obscure text.
 */
class EditorDecorationRenderer {
  fun DrawScope.drawBackgrounds(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.decorations.forEach { decoration ->
        if (decoration.style != EditorDecorationStyle.BACKGROUND) return@forEach
        val color = Color(requireNotNull(decoration.backgroundArgb))
        decoration.fragments.forEach { fragment ->
          drawRect(
            color = color,
            topLeft = Offset(fragment.leftPx, fragment.topPx),
            size = Size(fragment.rightPx - fragment.leftPx, fragment.bottomPx - fragment.topPx),
          )
        }
      }
    }
  }

  fun DrawScope.drawForegrounds(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.decorations.forEach { decoration ->
        if (decoration.style == EditorDecorationStyle.BACKGROUND) return@forEach
        val color = Color(decoration.colorArgb)
        decoration.fragments.forEach { fragment ->
          when (decoration.style) {
            EditorDecorationStyle.BACKGROUND -> Unit
            EditorDecorationStyle.UNDERLINE -> drawUnderline(fragment, color, decoration.thicknessPx)
            EditorDecorationStyle.WAVY_UNDERLINE -> drawWavyUnderline(fragment, color, decoration.thicknessPx)
            EditorDecorationStyle.DOTTED_UNDERLINE -> drawDottedUnderline(fragment, color, decoration.thicknessPx)
            EditorDecorationStyle.OUTLINE -> drawRect(
              color = color,
              topLeft = Offset(fragment.leftPx, fragment.topPx),
              size = Size(fragment.rightPx - fragment.leftPx, fragment.bottomPx - fragment.topPx),
              style = Stroke(width = decoration.thicknessPx),
            )
          }
        }
      }
    }
  }

  private fun DrawScope.drawUnderline(rect: EditorDrawRect, color: Color, thicknessPx: Float) {
    val y = (rect.bottomPx - thicknessPx / 2f).coerceAtLeast(rect.topPx)
    drawLine(
      color = color,
      start = Offset(rect.leftPx, y),
      end = Offset(rect.rightPx, y),
      strokeWidth = thicknessPx,
      cap = StrokeCap.Round,
    )
  }

  private fun DrawScope.drawWavyUnderline(rect: EditorDrawRect, color: Color, thicknessPx: Float) {
    val width = rect.rightPx - rect.leftPx
    if (width <= 0f) return
    val step = (thicknessPx * 3f).coerceAtLeast(3f)
    val segmentCount = min(512, ceil(width / step).toInt().coerceAtLeast(1))
    val actualStep = width / segmentCount
    val centerY = rect.bottomPx - thicknessPx
    val amplitude = (thicknessPx * 1.35f).coerceAtMost((rect.bottomPx - rect.topPx) / 3f)
    val path = Path().apply {
      moveTo(rect.leftPx, centerY)
      for (index in 1..segmentCount) {
        val x = rect.leftPx + actualStep * index
        val y = centerY + if (index % 2 == 0) -amplitude else amplitude
        lineTo(x, y)
      }
    }
    drawPath(path, color, style = Stroke(width = thicknessPx, cap = StrokeCap.Round))
  }

  private fun DrawScope.drawDottedUnderline(rect: EditorDrawRect, color: Color, thicknessPx: Float) {
    val width = rect.rightPx - rect.leftPx
    if (width <= 0f) return
    val radius = (thicknessPx / 2f).coerceAtLeast(0.5f)
    val step = (thicknessPx * 3f).coerceAtLeast(3f)
    val count = min(1024, ceil(width / step).toInt().coerceAtLeast(1))
    val y = rect.bottomPx - radius
    repeat(count) { index ->
      val x = rect.leftPx + index * step
      if (x <= rect.rightPx) drawCircle(color = color, radius = radius, center = Offset(x, y))
    }
  }
}
