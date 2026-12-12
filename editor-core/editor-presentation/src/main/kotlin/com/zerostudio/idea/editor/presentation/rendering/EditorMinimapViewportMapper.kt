package com.zerostudio.idea.editor.presentation.rendering

import kotlin.math.max
import kotlin.math.min

/**
 * Converts logical-line viewport state to minimap track geometry and pointer
 * positions back to logical lines. All ratios use Double intermediates so
 * multi-million-line documents retain stable mapping precision.
 */
class EditorMinimapViewportMapper {
  fun mapViewport(
    totalLogicalLines: Long,
    firstVisibleLogicalLine: Long,
    visibleLogicalLineCount: Long,
    track: EditorDrawRect,
    minimumThumbHeightPx: Float = 12f,
  ): EditorDrawRect {
    require(totalLogicalLines > 0L)
    require(firstVisibleLogicalLine >= 0L && firstVisibleLogicalLine < totalLogicalLines)
    require(visibleLogicalLineCount > 0L)
    require(track.leftPx < track.rightPx && track.topPx < track.bottomPx)
    require(minimumThumbHeightPx.isFinite() && minimumThumbHeightPx > 0f)

    val trackHeight = track.bottomPx - track.topPx
    require(trackHeight.isFinite()) { "Minimap track height must be finite" }
    val totalLines = totalLogicalLines.toDouble()
    val visibleEndExclusive = min(
      totalLines,
      firstVisibleLogicalLine.toDouble() + visibleLogicalLineCount.toDouble(),
    )
    val rawTop = track.topPx.toDouble() +
      (firstVisibleLogicalLine.toDouble() / totalLines) * trackHeight.toDouble()
    val rawHeight = ((visibleEndExclusive - firstVisibleLogicalLine.toDouble()) / totalLines) *
      trackHeight.toDouble()
    val thumbHeight = min(trackHeight.toDouble(), max(minimumThumbHeightPx.toDouble(), rawHeight))
    val top = rawTop.coerceIn(track.topPx.toDouble(), (track.bottomPx - thumbHeight).coerceAtLeast(track.topPx.toDouble()))
    return EditorDrawRect(track.leftPx, top.toFloat(), track.rightPx, (top + thumbHeight).toFloat(), 0)
  }

  fun logicalLineAt(
    pointerYPx: Float,
    totalLogicalLines: Long,
    trackTopPx: Float,
    trackHeightPx: Float,
  ): Long {
    require(totalLogicalLines > 0L)
    require(pointerYPx.isFinite() && trackTopPx.isFinite())
    require(trackHeightPx.isFinite() && trackHeightPx > 0f)
    val ratio = ((pointerYPx.toDouble() - trackTopPx.toDouble()) / trackHeightPx.toDouble())
      .coerceIn(0.0, 1.0)
    return (ratio * totalLogicalLines.toDouble()).toLong().coerceIn(0L, totalLogicalLines - 1L)
  }
}
