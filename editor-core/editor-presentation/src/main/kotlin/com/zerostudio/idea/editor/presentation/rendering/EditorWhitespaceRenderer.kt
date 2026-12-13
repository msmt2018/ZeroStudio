package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * Paints layout-resolved whitespace marks and indentation guides.
 *
 * The renderer does not inspect source text, infer tab stops, or enumerate
 * document lines. Its work is bounded by the immutable visible-frame payload.
 */
class EditorWhitespaceRenderer {
  fun DrawScope.drawIndentGuides(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.indentGuides.forEach { guide ->
        drawRect(
          color = Color(guide.colorArgb),
          topLeft = Offset(guide.leftPx, guide.topPx),
          size = Size(guide.rightPx - guide.leftPx, guide.bottomPx - guide.topPx),
        )
      }
    }
  }

  fun DrawScope.drawWhitespaceMarks(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.whitespaceMarks.forEach { mark ->
        val color = Color(mark.colorArgb)
        when (mark.kind) {
          EditorWhitespaceKind.SPACE ->
            drawCircle(color = color, radius = mark.radiusPx, center = Offset(mark.xPx, mark.centerYPx))
          EditorWhitespaceKind.TAB -> {
            val endX = mark.xPx + mark.extentPx
            drawLine(
              color = color,
              start = Offset(mark.xPx, mark.centerYPx),
              end = Offset(endX, mark.centerYPx),
              strokeWidth = mark.radiusPx * 1.4f,
              cap = StrokeCap.Round,
            )
            val arrow = Path().apply {
              moveTo(endX - mark.radiusPx * 2f, mark.centerYPx - mark.radiusPx * 1.5f)
              lineTo(endX, mark.centerYPx)
              lineTo(endX - mark.radiusPx * 2f, mark.centerYPx + mark.radiusPx * 1.5f)
            }
            drawPath(arrow, color, style = Stroke(width = mark.radiusPx))
          }
          EditorWhitespaceKind.LINE_BREAK -> {
            val endX = mark.xPx + mark.extentPx
            val path = Path().apply {
              moveTo(mark.xPx, mark.centerYPx - mark.radiusPx)
              lineTo(endX, mark.centerYPx - mark.radiusPx)
              lineTo(endX - mark.radiusPx * 1.5f, mark.centerYPx - mark.radiusPx * 2.5f)
              moveTo(endX, mark.centerYPx - mark.radiusPx)
              lineTo(endX - mark.radiusPx * 1.5f, mark.centerYPx + mark.radiusPx * 0.5f)
            }
            drawPath(path, color, style = Stroke(width = mark.radiusPx))
          }
        }
      }
    }
  }
}
