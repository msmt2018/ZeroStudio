package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * Draws a pre-sampled minimap frame. Work is strictly bounded by the model's
 * sample/segment budgets; source text and full-document layout are never read.
 */
class EditorMinimapRenderer {
  fun DrawScope.draw(frame: EditorMinimapFrame) {
    val bounds = frame.bounds
    val left = bounds.leftPx.coerceAtLeast(0f)
    val top = bounds.topPx.coerceAtLeast(0f)
    val right = bounds.rightPx.coerceAtMost(size.width)
    val bottom = bounds.bottomPx.coerceAtMost(size.height)
    if (left >= right || top >= bottom) return

    clipRect(left = left, top = top, right = right, bottom = bottom) {
      drawRect(
        color = Color(frame.trackColorArgb),
        topLeft = Offset(left, top),
        size = Size(right - left, bottom - top),
      )
      val documentLines = frame.model.totalLogicalLines.toDouble()
      val trackHeight = bounds.bottomPx - bounds.topPx
      frame.model.samples.forEach { sample ->
        val sampleTop = bounds.topPx +
          (sample.firstLogicalLine.toDouble() / documentLines * trackHeight.toDouble()).toFloat()
        val sampleBottom = bounds.topPx +
          (sample.endLogicalLineExclusive.toDouble() / documentLines * trackHeight.toDouble()).toFloat()
        val yTop = sampleTop.coerceIn(top, bottom)
        val yBottom = sampleBottom.coerceIn(yTop, bottom)
        if (yBottom <= yTop) return@forEach

        sample.segments.forEach { segment ->
          val xLeft = bounds.leftPx + segment.startColumnRatio * (bounds.rightPx - bounds.leftPx)
          val xRight = bounds.leftPx + segment.endColumnRatio * (bounds.rightPx - bounds.leftPx)
          val clippedLeft = xLeft.coerceIn(left, right)
          val clippedRight = xRight.coerceIn(clippedLeft, right)
          if (clippedRight > clippedLeft) {
            drawRect(
              color = Color(segment.colorArgb),
              topLeft = Offset(clippedLeft, yTop),
              size = Size(clippedRight - clippedLeft, (yBottom - yTop).coerceAtLeast(1f)),
            )
          }
        }
      }

      val viewport = frame.viewport
      drawRect(
        color = Color(frame.viewportColorArgb),
        topLeft = Offset(viewport.leftPx, viewport.topPx),
        size = Size(viewport.rightPx - viewport.leftPx, viewport.bottomPx - viewport.topPx),
      )
      drawRect(
        color = Color(frame.viewportOutlineArgb),
        topLeft = Offset(viewport.leftPx, viewport.topPx),
        size = Size(viewport.rightPx - viewport.leftPx, viewport.bottomPx - viewport.topPx),
        style = Stroke(width = 1f),
      )
    }
  }
}
