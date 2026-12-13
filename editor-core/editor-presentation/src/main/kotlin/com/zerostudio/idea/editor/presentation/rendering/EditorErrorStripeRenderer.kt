package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect

/**
 * Renders the already-aggregated overview track at the editor's trailing edge.
 *
 * Mapping document offsets to normalized scroll coordinates and aggregation
 * across providers are viewport/model responsibilities. This renderer consumes
 * at most MAX_MARKERS immutable markers and never scans the document.
 */
class EditorErrorStripeRenderer {
  fun DrawScope.draw(frame: EditorDrawFrame) {
    val stripe = frame.errorStripe ?: return
    val right = frame.viewportWidthPx.coerceAtMost(size.width)
    val bottom = frame.viewportHeightPx.coerceAtMost(size.height)
    val stripeRight = minOf(stripe.leftPx + stripe.widthPx, right)
    val stripeBottom = minOf(stripe.topPx + stripe.heightPx, bottom)
    if (stripe.leftPx >= stripeRight || stripe.topPx >= stripeBottom) return

    clipRect(left = stripe.leftPx, top = stripe.topPx, right = stripeRight, bottom = stripeBottom) {
      drawRect(
        color = Color(stripe.trackColorArgb),
        topLeft = Offset(stripe.leftPx, stripe.topPx),
        size = Size(stripeRight - stripe.leftPx, stripeBottom - stripe.topPx),
      )
      stripe.markers.forEach { marker ->
        val markerTop = stripe.topPx + marker.startRatio * stripe.heightPx
        val markerBottom = stripe.topPx + marker.endRatio * stripe.heightPx
        if (markerBottom <= stripe.topPx || markerTop >= stripeBottom) return@forEach
        val minHeight = 2f.coerceAtMost(stripe.heightPx)
        val visibleTop = markerTop.coerceAtLeast(stripe.topPx)
        val visibleBottom = markerBottom.coerceAtLeast(visibleTop + minHeight).coerceAtMost(stripeBottom)
        drawRect(
          color = Color(marker.colorArgb),
          topLeft = Offset(stripe.leftPx, visibleTop),
          size = Size(stripeRight - stripe.leftPx, visibleBottom - visibleTop),
        )
      }
    }
  }
}
