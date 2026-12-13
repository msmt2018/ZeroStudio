package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Queries an already merged, version-pinned decoration set for a visible byte range.
 * A prefix-maximum-end directory skips entries that cannot overlap the query; returned values
 * are bounded and preserve the merger's deterministic ordering.
 */
class VisibleDecorationQuery {
  fun query(
    decorations: List<SourcedDecoration>,
    documentVersion: DocumentVersion,
    visibleRange: TextRange,
    limit: Int = 4096,
  ): List<SourcedDecoration> {
    require(limit > 0)
    if (visibleRange.isEmpty || decorations.isEmpty()) return emptyList()
    val ordered = decorations.sortedBy { it.decoration.range.start.byteOffset }
    val prefixMaxEnd = LongArray(ordered.size)
    var maxEnd = Long.MIN_VALUE
    ordered.forEachIndexed { index, item ->
      maxEnd = maxOf(maxEnd, item.decoration.range.end.byteOffset)
      prefixMaxEnd[index] = maxEnd
    }

    var low = 0
    var high = prefixMaxEnd.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (prefixMaxEnd[middle] >= visibleRange.start.byteOffset) high = middle
      else low = middle + 1
    }

    val result = ArrayList<SourcedDecoration>(minOf(limit, 64))
    var index = low
    while (index < ordered.size && result.size < limit) {
      val item = ordered[index++]
      val range = item.decoration.range
      if (range.start.byteOffset >= visibleRange.end.byteOffset) break
      if (item.decoration.documentVersion != documentVersion) continue
      val intersects = if (range.isEmpty) {
        range.start.byteOffset >= visibleRange.start.byteOffset &&
          range.start.byteOffset < visibleRange.end.byteOffset
      } else {
        range.start.byteOffset < visibleRange.end.byteOffset &&
          visibleRange.start.byteOffset < range.end.byteOffset
      }
      if (intersects) result += item
    }
    return Collections.unmodifiableList(result)
  }
}
