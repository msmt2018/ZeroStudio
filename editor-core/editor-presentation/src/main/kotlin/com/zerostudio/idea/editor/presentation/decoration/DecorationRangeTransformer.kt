package com.zerostudio.idea.editor.presentation.decoration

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
    var previous: TextRange? = null
    var cumulativeDelta = 0L
    for (edit in this.edits) {
      val prior = previous
      if (prior != null) {
        require(edit.oldRange.start.byteOffset >= prior.end.byteOffset) { "Edit mappings overlap or are unordered" }
        require(!(prior.isEmpty && edit.oldRange.start == prior.start)) {
          "Multiple edits at the same insertion point are ambiguous"
        }
      }
      val expectedNewStart = safeSignedAdd(edit.oldRange.start.byteOffset, cumulativeDelta)
      require(expectedNewStart >= 0L && edit.newRange.start.byteOffset == expectedNewStart) {
        "New edit range does not match the cumulative prior byte delta"
      }
      previous = edit.oldRange
      cumulativeDelta = safeSignedAdd(cumulativeDelta, edit.byteDelta)
    }
  }

  private fun safeSignedAdd(left: Long, right: Long): Long {
    val result = left + right
    require(!((right > 0L && result < left) || (right < 0L && result > left))) {
      "Cumulative byte delta overflow"
    }
    return result
  }
}

/** Rebases decorations across exact committed edits; touched ranges are discarded. */
class DecorationRangeTransformer {
  fun transform(batch: DecorationBatch, edits: DecorationEditBatch): DecorationBatch? {
    if (batch.documentId != edits.documentId || batch.documentVersion != edits.fromVersion) return null
    val scope = batch.computedRange
    if (scope != null && edits.edits.any { intersectsOrTouchesScope(it.oldRange, scope) }) return null
    val mappedDecorations = batch.decorations.mapNotNull { decoration ->
      transformRange(decoration.range, edits.edits)?.let {
        decoration.copy(range = it, documentVersion = edits.toVersion)
      }
    }
    val mappedScope = scope?.let { transformRange(it, edits.edits) ?: return null }
    return DecorationBatch(batch.documentId, edits.toVersion, batch.sourceId, batch.sourcePriority,
      mappedDecorations, mappedScope)
  }

  private fun transformRange(range: TextRange, mappings: List<DecorationEditMapping>): TextRange? {
    var delta = 0L
    for (mapping in mappings) {
      val old = mapping.oldRange
      if (range.end.byteOffset <= old.start.byteOffset) break
      if (range.start.byteOffset >= old.end.byteOffset) {
        delta = safeSignedAdd(delta, mapping.byteDelta) ?: return null
        continue
      }
      return null
    }
    val start = safeOffsetAdd(range.start.byteOffset, delta) ?: return null
    val end = safeOffsetAdd(range.end.byteOffset, delta) ?: return null
    return TextRange(TextOffset(start), TextOffset(end))
  }

  private fun intersectsOrTouchesScope(edit: TextRange, scope: TextRange): Boolean =
    if (edit.isEmpty) edit.start.byteOffset in scope.start.byteOffset..scope.end.byteOffset
    else edit.start.byteOffset < scope.end.byteOffset && scope.start.byteOffset < edit.end.byteOffset

  private fun safeSignedAdd(left: Long, right: Long): Long? {
    val result = left + right
    if ((right > 0L && result < left) || (right < 0L && result > left)) return null
    return result
  }

  private fun safeOffsetAdd(offset: Long, delta: Long): Long? {
    val result = safeSignedAdd(offset, delta) ?: return null
    return result.takeIf { it >= 0L }
  }
}
