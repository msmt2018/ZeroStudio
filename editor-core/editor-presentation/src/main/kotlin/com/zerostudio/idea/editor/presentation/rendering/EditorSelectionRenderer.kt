package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * Paints selection backgrounds and carets from layout-resolved frame geometry.
 *
 * Caret blink and visibility policy are owned by editor-runtime. This renderer
 * is deterministic and performs no clock reads, state mutation, or allocation
 * proportional to the document size.
 */
class EditorSelectionRenderer {
  fun DrawScope.drawSelectionBackgrounds(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.selectionBackgrounds.forEach { rect ->
        drawRect(
          color = Color(rect.colorArgb),
          topLeft = Offset(rect.leftPx, rect.topPx),
          size = Size(rect.rightPx - rect.leftPx, rect.bottomPx - rect.topPx),
        )
      }
    }
  }

  fun DrawScope.drawCarets(frame: EditorDrawFrame) {
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    if (right <= frame.gutterWidthPx || bottom <= 0f) return

    clipRect(left = frame.gutterWidthPx, top = 0f, right = right, bottom = bottom) {
      frame.carets.forEach { caret ->
        if (!caret.visible) return@forEach
        val color = Color(caret.colorArgb)
        when (caret.shape) {
          EditorCaretShape.BAR -> drawRect(
            color = color,
            topLeft = Offset(caret.xPx, caret.topPx),
            size = Size(caret.widthPx, caret.bottomPx - caret.topPx),
          )
          EditorCaretShape.BLOCK -> drawRect(
            color = color.copy(alpha = 0.38f),
            topLeft = Offset(caret.xPx, caret.topPx),
            size = Size(caret.widthPx, caret.bottomPx - caret.topPx),
          )
          EditorCaretShape.UNDERLINE -> drawRect(
            color = color,
            topLeft = Offset(caret.xPx, caret.bottomPx - caret.widthPx),
            size = Size(caret.widthPx.coerceAtLeast(1f), caret.widthPx),
          )
        }
      }
    }
  }
}
