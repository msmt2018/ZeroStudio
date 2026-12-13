package com.zerostudio.idea.editor.presentation.layout

import java.text.BreakIterator
import java.util.Collections
import java.util.Locale

/**
 * Grapheme-boundary index for one bounded UTF-16 text window.
 *
 * The index is deliberately window-scoped: callers must provide text already
 * sliced from the versioned document/layout window. It never requests or
 * materializes document-wide text. Boundary semantics follow the platform
 * BreakIterator implementation and its Unicode data version.
 */
class GraphemeLayoutIndex(
  val windowStartUtf16: Long,
  text: String,
  locale: Locale = Locale.ROOT,
) {
  val windowEndUtf16: Long
  private val boundaries: IntArray
  val graphemeCount: Int
    get() = boundaries.size - 1

  init {
    require(windowStartUtf16 >= 0L)
    require(text.length <= MAX_WINDOW_UTF16_UNITS) {
      "Grapheme indexing is restricted to a bounded text window"
    }
    windowEndUtf16 = Math.addExact(windowStartUtf16, text.length.toLong())

    val iterator = BreakIterator.getCharacterInstance(locale)
    iterator.setText(text)
    val result = ArrayList<Int>(minOf(text.length + 1, INITIAL_BOUNDARY_CAPACITY))
    var boundary = iterator.first()
    while (boundary != BreakIterator.DONE) {
      result.add(boundary)
      boundary = iterator.next()
    }
    if (result.isEmpty() || result.first() != 0) result.add(0, 0)
    if (result.last() != text.length) result.add(text.length)
    boundaries = result.toIntArray()
  }

  /** Returns true when [absoluteUtf16Offset] is a grapheme boundary in this window. */
  fun isBoundary(absoluteUtf16Offset: Long): Boolean {
    val local = toLocalOffsetOrNull(absoluteUtf16Offset) ?: return false
    return boundaries.binarySearch(local) >= 0
  }

  /** Returns the nearest boundary at or before the supplied absolute UTF-16 offset. */
  fun floorBoundary(absoluteUtf16Offset: Long): Long {
    val local = toLocalOffset(absoluteUtf16Offset)
    val found = boundaries.binarySearch(local)
    val index = if (found >= 0) found else (-found - 2).coerceAtLeast(0)
    return windowStartUtf16 + boundaries[index]
  }

  /** Returns the nearest boundary at or after the supplied absolute UTF-16 offset. */
  fun ceilBoundary(absoluteUtf16Offset: Long): Long {
    val local = toLocalOffset(absoluteUtf16Offset)
    val found = boundaries.binarySearch(local)
    val index = if (found >= 0) found else (-found - 1).coerceAtMost(boundaries.lastIndex)
    return windowStartUtf16 + boundaries[index]
  }

  /** Returns the previous boundary, clamped to the start of this window. */
  fun previousBoundary(absoluteUtf16Offset: Long): Long {
    val local = toLocalOffset(absoluteUtf16Offset)
    val found = boundaries.binarySearch(local)
    val index = (if (found >= 0) found - 1 else -found - 2).coerceAtLeast(0)
    return windowStartUtf16 + boundaries[index]
  }

  /** Returns the next boundary, clamped to the end of this window. */
  fun nextBoundary(absoluteUtf16Offset: Long): Long {
    val local = toLocalOffset(absoluteUtf16Offset)
    val found = boundaries.binarySearch(local)
    val index = (if (found >= 0) found + 1 else -found - 1)
      .coerceAtMost(boundaries.lastIndex)
    return windowStartUtf16 + boundaries[index]
  }

  /** Immutable snapshot of absolute UTF-16 grapheme boundaries, including both window edges. */
  fun boundaryOffsets(): List<Long> = Collections.unmodifiableList(
    boundaries.map { windowStartUtf16 + it },
  )

  private fun toLocalOffset(absoluteOffset: Long): Int {
    require(absoluteOffset in windowStartUtf16..windowEndUtf16) {
      "Offset is outside this grapheme window"
    }
    return (absoluteOffset - windowStartUtf16).toInt()
  }

  private fun toLocalOffsetOrNull(absoluteOffset: Long): Int? =
    if (absoluteOffset in windowStartUtf16..windowEndUtf16) {
      (absoluteOffset - windowStartUtf16).toInt()
    } else {
      null
    }

  companion object {
    const val MAX_WINDOW_UTF16_UNITS = 1024 * 1024
    private const val INITIAL_BOUNDARY_CAPACITY = 4096
  }
}
