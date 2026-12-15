package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Bounded half-open range query over one immutable decoration-store snapshot.
 *
 * The query is independent of pixel geometry. Layout owns document-byte to visual-fragment
 * mapping; this class selects only provider facts that can affect the requested viewport.
 */
class VisibleDecorationQuery(
  private val merger: DecorationMerger = DecorationMerger(),
  private val defaultLimit: Int = DEFAULT_MAX_VISIBLE_DECORATIONS,
) {
  init { require(defaultLimit > 0) }

  fun query(
    snapshot: DecorationStoreSnapshot,
    visibleRange: TextRange,
    limit: Int = defaultLimit,
  ): List<DecorationEntry> {
    require(limit > 0)
    val ordered = merger.merge(snapshot)
    val first = snapshot.firstCandidateIndex(visibleRange.start.byteOffset)
    val endExclusive = snapshot.endCandidateIndex(
      visibleRange.end.byteOffset,
      includeEqualStart = visibleRange.isEmpty,
    )
    val result = ArrayList<DecorationEntry>(minOf(limit, (endExclusive - first).coerceAtLeast(0)))
    for (index in first until endExclusive) {
      val entry = ordered[index]
      if (intersects(entry.decoration.range, visibleRange)) {
        result += entry
        if (result.size == limit) break
      }
    }
    return Collections.unmodifiableList(result)
  }

  private fun intersects(left: TextRange, right: TextRange): Boolean {
    if (left.isEmpty && right.isEmpty) {
      return left.start.byteOffset == right.start.byteOffset
    }
    if (left.isEmpty) {
      return left.start.byteOffset >= right.start.byteOffset &&
        left.start.byteOffset < right.end.byteOffset
    }
    if (right.isEmpty) {
      return right.start.byteOffset >= left.start.byteOffset &&
        right.start.byteOffset < left.end.byteOffset
    }
    return left.start.byteOffset < right.end.byteOffset &&
      right.start.byteOffset < left.end.byteOffset
  }

  companion object {
    const val DEFAULT_MAX_VISIBLE_DECORATIONS: Int = 16_384
  }
}
