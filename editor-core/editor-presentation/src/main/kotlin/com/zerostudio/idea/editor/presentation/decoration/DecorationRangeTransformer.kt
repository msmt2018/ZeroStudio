package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** One exact simultaneous edit mapping from old to committed canonical UTF-8 byte coordinates. */
data class DecorationEditMapping(val oldRange: TextRange, val newRange: TextRange) {
  val byteDelta: Long get() = newRange.length - oldRange.length
}

class DecorationEditBatch(
  val documentId: DocumentId,
  val fromVersion: DocumentVersion,
  val toVersion: DocumentVersion,
  edits: List<DecorationEditMapping>,
) {
  val edits: List<DecorationEditMapping> = Collections.unmodifiableList(ArrayList(edits))

  init {
    require(toVersion.value > fromVersion.value)
    var previousEnd = -1L
    var cumulativeDelta = 0L
    for (edit in this.edits) {
      require(edit.oldRange.start.byteOffset >= previousEnd) { "Edit mappings overlap or are unordered" }
      val expectedNewStart = safeAdd(edit.oldRange.start.byteOffset, cumulativeDelta)
      require(edit.newRange.start.byteOffset == expectedNewStart) {
        "New edit range does not match the cumulative prior byte delta"
      }
      previousEnd = edit.oldRange.end.byteOffset
      cumulativeDelta = safeAdd(cumulativeDelta, edit.byteDelta)
    }
  }

  private fun safeAdd(left: Long, right: Long): Long {
    val result = left + right
    require((right >= 0L && result >= left) || (right < 0L && result <= left))
    require(result >= 0L)
    return result
  }
}

/**
 * Rebases provider decorations through one exact committed edit batch.
 * Decorations touched by an edit are discarded; unaffected ranges before edits stay fixed and
 * ranges after edits shift by cumulative byte delta. Partial provider shards are discarded when
 * any edit touches their computed scope because their completeness guarantee is then stale.
 */
class DecorationRangeTransformer {
  fun transform(batch: DecorationBatch, edits: DecorationEditBatch): DecorationBatch? {
    if (batch.documentId != edits.documentId || batch.documentVersion != edits.fromVersion) return null
    val scope = batch.computedRange
    if (scope != null && edits.edits.any { intersectsOrTouchesScope(it.oldRange, scope) }) return null

    val mappedDecorations = batch.decorations.mapNotNull { decoration ->
      transformRange(decoration.range, edits.edits)?.let { decoration.copy(
        range = it,
        documentVersion = edits.toVersion,
      ) }
    }
    val mappedScope = scope?.let { transformRange(it, edits.edits) ?: return null }
    return DecorationBatch(
      documentId = batch.documentId,
      documentVersion = edits.toVersion,
      sourceId = batch.sourceId,
      sourcePriority = batch.sourcePriority,
      decorations = mappedDecorations,
      computedRange = mappedScope,
    )
  }

  private fun transformRange(
    range: TextRange,
    mappings: List<DecorationEditMapping>,
  ): TextRange? {
    var delta = 0L
    for (mapping in mappings) {
      val old = mapping.oldRange
      if (range.end.byteOffset <= old.start.byteOffset) break
      if (range.start.byteOffset >= old.end.byteOffset) {
        delta = safeAdd(delta, mapping.byteDelta) ?: return null
        continue
      }
      return null
    }
    val start = safeAdd(range.start.byteOffset, delta) ?: return null
    val end = safeAdd(range.end.byteOffset, delta) ?: return null
    return TextRange(TextOffset(start), TextOffset(end))
  }

  private fun intersectsOrTouchesScope(edit: TextRange, scope: TextRange): Boolean =
    if (edit.isEmpty) edit.start.byteOffset in scope.start.byteOffset..scope.end.byteOffset
    else edit.start.byteOffset < scope.end.byteOffset && scope.start.byteOffset < edit.end.byteOffset

  private fun safeAdd(left: Long, right: Long): Long? {
    val result = left + right
    if ((right >= 0L && result < left) || (right < 0L && result > left) || result < 0L) return null
    return result
  }
}
