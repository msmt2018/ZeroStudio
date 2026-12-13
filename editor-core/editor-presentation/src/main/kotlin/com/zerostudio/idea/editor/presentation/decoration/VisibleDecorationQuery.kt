package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Builds a reusable interval index for one decoration revision. The index filters stale versions
 * once, sorts deterministically and stores prefix maximum ends; viewport queries then use binary
 * search and visit only candidate entries rather than sorting the full provider result per frame.
 */
class VisibleDecorationQuery(
  decorations: List<SourcedDecoration>,
  documentVersion: DocumentVersion,
  private val maxInputDecorations: Int = 100_000,
) {
  private val ordered: List<SourcedDecoration>
  private val prefixMaxEnd: LongArray

  init {
    require(maxInputDecorations > 0)
    require(decorations.size <= maxInputDecorations) { "Decoration input exceeds the index budget" }
    ordered = Collections.unmodifiableList(
      decorations.asSequence().filter { it.decoration.documentVersion == documentVersion }
        .sortedWith(compareBy<SourcedDecoration> { it.decoration.range.start.byteOffset }
          .thenByDescending { it.decoration.priority }
          .thenByDescending { it.sourcePriority }
          .thenBy { it.sourceId }
          .thenBy { it.decoration.id })
        .toList(),
    )
    prefixMaxEnd = LongArray(ordered.size)
    var maxEnd = Long.MIN_VALUE
    ordered.forEachIndexed { index, item ->
      maxEnd = maxOf(maxEnd, item.decoration.range.end.byteOffset)
      prefixMaxEnd[index] = maxEnd
    }
  }

  fun query(visibleRange: TextRange, limit: Int = 4096): List<SourcedDecoration> {
    require(limit > 0)
    if (visibleRange.isEmpty || ordered.isEmpty()) return emptyList()
    var low = 0
    var high = prefixMaxEnd.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (prefixMaxEnd[middle] >= visibleRange.start.byteOffset) high = middle else low = middle + 1
    }

    val result = ArrayList<SourcedDecoration>(minOf(limit, 64))
    var index = low
    while (index < ordered.size && result.size < limit) {
      val item = ordered[index++]
      val range = item.decoration.range
      if (range.start.byteOffset >= visibleRange.end.byteOffset) break
      val intersects = if (range.isEmpty) {
        range.start.byteOffset >= visibleRange.start.byteOffset && range.start.byteOffset < visibleRange.end.byteOffset
      } else {
        range.start.byteOffset < visibleRange.end.byteOffset && visibleRange.start.byteOffset < range.end.byteOffset
      }
      if (intersects) result += item
    }
    return Collections.unmodifiableList(result)
  }
}
