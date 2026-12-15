package com.zerostudio.idea.editor.document.paging

/**
 * Plans bounded byte windows for a logical line that may be much larger than a resident page.
 *
 * The planner operates only on canonical UTF-8 byte offsets and never allocates line contents.
 * It does not claim that a raw window edge is a UTF-8 scalar or CRLF boundary; callers must
 * pass the returned range through [PageBoundaryResolver] with the required overlap bytes before
 * decoding or exposing it as a user-visible text segment.
 */
class LongLineWindowPlanner(
  private val maximumWindowBytes: Long,
) {
  init {
    require(maximumWindowBytes > 0L) { "Maximum window size must be positive" }
  }

  data class Window(
    val lineStartByteOffset: Long,
    val lineEndByteOffset: Long,
    val windowStartByteOffset: Long,
    val windowEndByteOffset: Long,
    val targetByteOffset: Long,
  ) {
    val byteLength: Long
      get() = windowEndByteOffset - windowStartByteOffset

    val isWholeLine: Boolean
      get() = windowStartByteOffset == lineStartByteOffset &&
        windowEndByteOffset == lineEndByteOffset

    init {
      require(lineStartByteOffset >= 0L)
      require(lineEndByteOffset >= lineStartByteOffset)
      require(windowStartByteOffset >= lineStartByteOffset)
      require(windowEndByteOffset <= lineEndByteOffset)
      require(windowEndByteOffset >= windowStartByteOffset)
      require(targetByteOffset in lineStartByteOffset..lineEndByteOffset)
      require(targetByteOffset in windowStartByteOffset..windowEndByteOffset)
    }
  }

  /**
   * Selects a window containing [targetByteOffset], biased toward a centered viewport.
   * The target may be at the logical line end (caret position after the final byte).
   */
  fun plan(
    lineStartByteOffset: Long,
    lineByteLength: Long,
    targetByteOffset: Long,
  ): Window {
    require(lineStartByteOffset >= 0L) { "Line start must be non-negative" }
    require(lineByteLength >= 0L) { "Line length must be non-negative" }
    val lineEnd = Math.addExact(lineStartByteOffset, lineByteLength)
    require(targetByteOffset in lineStartByteOffset..lineEnd) {
      "Target offset must lie within the logical line"
    }

    if (lineByteLength <= maximumWindowBytes) {
      return Window(
        lineStartByteOffset,
        lineEnd,
        lineStartByteOffset,
        lineEnd,
        targetByteOffset,
      )
    }

    val halfWindow = maximumWindowBytes / 2L
    val proposedStart = if (targetByteOffset <= lineStartByteOffset + halfWindow) {
      lineStartByteOffset
    } else {
      targetByteOffset - halfWindow
    }
    val windowStart = minOf(proposedStart, lineEnd - maximumWindowBytes)
      .coerceAtLeast(lineStartByteOffset)
    val windowEnd = Math.addExact(windowStart, maximumWindowBytes)
    return Window(
      lineStartByteOffset = lineStartByteOffset,
      lineEndByteOffset = lineEnd,
      windowStartByteOffset = windowStart,
      windowEndByteOffset = windowEnd,
      targetByteOffset = targetByteOffset,
    )
  }
}
