package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlin.math.ceil

enum class ViewportPrefetchDirection { BEFORE, NONE, AFTER }

/** One bounded adjacent byte range to request outside the current visible range. */
data class ViewportPrefetchPlan(
  val direction: ViewportPrefetchDirection,
  val range: TextRange?,
  val velocityMultiplier: Int,
) {
  init {
    require(velocityMultiplier >= 0)
    require((direction == ViewportPrefetchDirection.NONE) == (range == null))
  }
}

/**
 * Converts measured scroll velocity into a bounded canonical UTF-8 prefetch range.
 * The caller supplies a measured byte estimate for one viewport; this class never guesses
 * text width or reads document content.
 */
class ViewportPrefetchPlanner(
  private val velocityStepPxPerSecond: Float = 900f,
  private val maxVelocityMultiplier: Int = 4,
) {
  init {
    require(velocityStepPxPerSecond.isFinite() && velocityStepPxPerSecond > 0f)
    require(maxVelocityMultiplier in 1..16)
  }

  fun plan(
    visibleRange: TextRange,
    documentByteLength: Long,
    scrollVelocityPxPerSecond: Float,
    estimatedViewportBytes: Long,
    maxPrefetchBytes: Long,
  ): ViewportPrefetchPlan {
    require(documentByteLength >= 0L)
    require(visibleRange.end.byteOffset <= documentByteLength)
    require(scrollVelocityPxPerSecond.isFinite())
    require(estimatedViewportBytes > 0L && maxPrefetchBytes > 0L)
    if (scrollVelocityPxPerSecond == 0f || visibleRange.isEmpty) {
      return ViewportPrefetchPlan(ViewportPrefetchDirection.NONE, null, 0)
    }

    val multiplier = ceil(kotlin.math.abs(scrollVelocityPxPerSecond) / velocityStepPxPerSecond)
      .toInt().coerceIn(1, maxVelocityMultiplier)
    val scaled = if (estimatedViewportBytes > Long.MAX_VALUE / multiplier) Long.MAX_VALUE
      else estimatedViewportBytes * multiplier.toLong()
    val requestBytes = minOf(scaled, maxPrefetchBytes)
    val direction = if (scrollVelocityPxPerSecond > 0f) ViewportPrefetchDirection.AFTER
      else ViewportPrefetchDirection.BEFORE

    val range = when (direction) {
      ViewportPrefetchDirection.AFTER -> {
        val start = visibleRange.end.byteOffset
        val end = minOf(documentByteLength, safeAdd(start, requestBytes))
        if (start == end) null else TextRange(TextOffset(start), TextOffset(end))
      }
      ViewportPrefetchDirection.BEFORE -> {
        val end = visibleRange.start.byteOffset
        val start = (end - requestBytes).coerceAtLeast(0L)
        if (start == end) null else TextRange(TextOffset(start), TextOffset(end))
      }
      ViewportPrefetchDirection.NONE -> null
    }
    return if (range == null) ViewportPrefetchPlan(ViewportPrefetchDirection.NONE, null, multiplier)
      else ViewportPrefetchPlan(direction, range, multiplier)
  }

  private fun safeAdd(left: Long, right: Long): Long =
    if (right > Long.MAX_VALUE - left) Long.MAX_VALUE else left + right
}
