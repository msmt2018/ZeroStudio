package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Deterministic provider merge and range coalescing for bounded renderer inputs.
 *
 * Provider-local IDs are namespaced by sourceId. Each source is independently admitted by the
 * version-fenced DecorationStore, so a partial provider result cannot replace another source.
 */
class DecorationMerger(
  private val maxDecorations: Int = DecorationStore.DEFAULT_MAX_DECORATIONS,
) {
  init { require(maxDecorations > 0) }

  fun merge(snapshot: DecorationStoreSnapshot): List<DecorationEntry> {
    require(snapshot.entries.size <= maxDecorations) {
      "Merged decoration count exceeds the configured renderer budget"
    }
    val ordered = snapshot.entries.sortedWith(
      compareBy<DecorationEntry> { it.decoration.range.start.byteOffset }
        .thenByDescending { it.decoration.priority }
        .thenBy { it.decoration.range.end.byteOffset }
        .thenBy { it.decoration.kind.ordinal }
        .thenBy { it.sourceId }
        .thenBy { it.decoration.id },
    )
    return Collections.unmodifiableList(ordered)
  }

  companion object {
    /** Merges overlapping or adjacent half-open ranges without widening across a gap. */
    fun coalesceRanges(ranges: List<TextRange>): List<TextRange> {
      if (ranges.isEmpty()) return emptyList()
      val ordered = ranges.sortedWith(
        compareBy<TextRange> { it.start.byteOffset }.thenBy { it.end.byteOffset },
      )
      val result = ArrayList<TextRange>(ordered.size)
      var start = ordered.first().start.byteOffset
      var end = ordered.first().end.byteOffset
      for (index in 1 until ordered.size) {
        val next = ordered[index]
        if (next.start.byteOffset <= end) {
          end = maxOf(end, next.end.byteOffset)
        } else {
          result += TextRange(TextOffset(start), TextOffset(end))
          start = next.start.byteOffset
          end = next.end.byteOffset
        }
      }
      result += TextRange(TextOffset(start), TextOffset(end))
      return Collections.unmodifiableList(result)
    }
  }
}
