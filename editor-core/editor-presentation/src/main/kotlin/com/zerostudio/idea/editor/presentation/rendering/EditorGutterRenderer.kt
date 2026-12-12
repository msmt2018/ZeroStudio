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

/** Draws the line-number and marker gutter for a bounded visible frame. */
class EditorGutterRenderer {
  fun DrawScope.draw(frame: EditorDrawFrame, textMeasurer: TextMeasurer) {
    val width = frame.gutterWidthPx.coerceAtMost(size.width)
    val height = frame.viewportHeightPx.coerceAtMost(size.height)
    if (width <= 0f || height <= 0f) return

    drawRect(
      color = Color(frame.gutterBackgroundArgb),
      topLeft = Offset.Zero,
      size = Size(width, height),
    )

    val numberStyle = TextStyle(
      color = Color(frame.lineNumberArgb),
      fontSize = (frame.gutterFontSizePx / (density * fontScale)).sp,
    )

    frame.lines.forEach { line ->
      val label = line.gutterLabel
      if (!label.isNullOrEmpty()) {
        val measured = textMeasurer.measure(
          text = AnnotatedString(label),
          style = numberStyle,
          overflow = TextOverflow.Clip,
          softWrap = false,
          maxLines = 1,
          constraints = Constraints(maxWidth = ceil(width).toInt().coerceAtLeast(1)),
        )
        val x = (width - frame.gutterHorizontalPaddingPx - measured.size.width).coerceAtLeast(0f)
        drawText(
          textLayoutResult = measured,
          topLeft = Offset(x, line.baselinePx - measured.firstBaseline),
        )
      }

      line.gutterMarkers
        .sortedByDescending(EditorGutterMarker::priority)
        .forEachIndexed { index, marker ->
          val radius = frame.gutterMarkerRadiusPx
          val center = Offset(
            x = frame.gutterHorizontalPaddingPx + radius + index * (radius * 2f + frame.gutterMarkerGapPx),
            y = (line.topPx + line.bottomPx) / 2f,
          )
          if (center.x - radius > width) return@forEachIndexed
          val color = Color(marker.colorArgb)
          when (marker.kind) {
            EditorGutterMarkerKind.BREAKPOINT ->
              drawCircle(color = color, radius = radius, center = center)
            EditorGutterMarkerKind.EXECUTION ->
              drawRect(
                color = color,
                topLeft = Offset(center.x - radius * 0.45f, center.y - radius),
                size = Size(radius * 0.9f, radius * 2f),
              )
            EditorGutterMarkerKind.ERROR,
            EditorGutterMarkerKind.WARNING ->
              drawCircle(color = color, radius = radius * 0.72f, center = center)
            EditorGutterMarkerKind.BOOKMARK ->
              drawRect(
                color = color,
                topLeft = Offset(center.x - radius * 0.7f, center.y - radius),
                size = Size(radius * 1.4f, radius * 2f),
              )
          }
        }
    }
  }
}
