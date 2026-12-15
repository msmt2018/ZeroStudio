package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.EditorDecoration
import java.util.Collections

/** A decoration with provider identity and priority for deterministic arbitration. */
data class SourcedDecoration(val sourceId: String, val sourcePriority: Int, val decoration: EditorDecoration) {
  init { require(sourceId.isNotBlank()) }
}

/** Stable provider merge with source-scoped identity and deterministic priority arbitration. */
class DecorationMerger {
  fun merge(input: List<SourcedDecoration>, maxDecorations: Int = 16_384): List<SourcedDecoration> {
    require(maxDecorations > 0)
    require(input.size <= maxDecorations * 4L) { "Decoration merge input exceeds its work budget" }
    val selected = LinkedHashMap<Pair<String, String>, SourcedDecoration>()
    for (candidate in input) {
      val key = candidate.sourceId to candidate.decoration.id
      val current = selected[key]
      if (current == null || compareWinner(candidate, current) < 0) selected[key] = candidate
    }
    val merged = selected.values.sortedWith(
      compareBy<SourcedDecoration> { it.decoration.range.start.byteOffset }
        .thenByDescending { it.decoration.priority }
        .thenByDescending(SourcedDecoration::sourcePriority)
        .thenBy { it.sourceId }
        .thenBy { it.decoration.id },
    )
    require(merged.size <= maxDecorations) { "Merged decoration count exceeds the visible decoration budget" }
    return Collections.unmodifiableList(merged)
  }

  private fun compareWinner(left: SourcedDecoration, right: SourcedDecoration): Int {
    compareValues(right.decoration.priority, left.decoration.priority).let { if (it != 0) return it }
    compareValues(right.sourcePriority, left.sourcePriority).let { if (it != 0) return it }
    compareValues(left.decoration.range.start.byteOffset, right.decoration.range.start.byteOffset)
      .let { if (it != 0) return it }
    compareValues(left.decoration.range.end.byteOffset, right.decoration.range.end.byteOffset)
      .let { if (it != 0) return it }
    return compareValues(left.decoration.label ?: "", right.decoration.label ?: "")
  }
}
