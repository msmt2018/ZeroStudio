package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import kotlin.math.ceil

/**
 * Paints layout-reserved inline labels such as inlay hints, Code Lens and
 * parameter hints. Hit testing, activation and accessibility semantics remain
 * host/runtime responsibilities; this class is a deterministic paint pass.
 */
class EditorInlineWidgetRenderer {
  fun DrawScope.draw(frame: EditorDrawFrame, textMeasurer: TextMeasurer) {
    frame.inlineWidgets.forEach { widget ->
      val bounds = widget.bounds
      val left = bounds.leftPx.coerceAtLeast(0f)
      val top = bounds.topPx.coerceAtLeast(0f)
      val right = bounds.rightPx.coerceAtMost(minOf(frame.viewportWidthPx, size.width))
      val bottom = bounds.bottomPx.coerceAtMost(minOf(frame.viewportHeightPx, size.height))
      if (left >= right || top >= bottom) return@forEach

      drawRect(
        color = Color(widget.backgroundArgb),
        topLeft = Offset(left, top),
        size = Size(right - left, bottom - top),
      )

      val contentLeft = left + widget.horizontalPaddingPx
      val contentRight = right - widget.horizontalPaddingPx
      if (contentLeft >= contentRight) return@forEach
      val fontSize = (widget.fontSizePx / (density * fontScale)).sp
      val layout = textMeasurer.measure(
        text = AnnotatedString(widget.label),
        style = TextStyle(color = Color(widget.textArgb), fontSize = fontSize),
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
        maxLines = 1,
        constraints = Constraints(maxWidth = ceil(contentRight - contentLeft).toInt().coerceAtLeast(1)),
      )
      val textTop = top + ((bottom - top - layout.size.height) / 2f).coerceAtLeast(0f)
      drawText(layout, topLeft = Offset(contentLeft, textTop))
    }
  }
}
