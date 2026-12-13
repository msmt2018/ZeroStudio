package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** One provider-owned decoration result; null scope means complete, non-null means one partial shard. */
class DecorationBatch(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val sourceId: String,
  val sourcePriority: Int,
  decorations: List<EditorDecoration>,
  val computedRange: TextRange? = null,
) {
  val decorations: List<EditorDecoration> = Collections.unmodifiableList(ArrayList(decorations))

  init {
    require(sourceId.isNotBlank())
    require(computedRange == null || !computedRange.isEmpty) { "Partial decoration scope must not be empty" }
    require(this.decorations.map(EditorDecoration::id).toSet().size == this.decorations.size) {
      "Decoration ids must be unique within a provider batch"
    }
    require(this.decorations.all { it.documentVersion == documentVersion }) {
      "Every decoration must match its batch document version"
    }
    require(computedRange == null || this.decorations.all { intersects(it.range, computedRange) }) {
      "Partial batches may contain only decorations intersecting their computed range"
    }
  }

  private fun intersects(left: TextRange, right: TextRange): Boolean =
    if (left.isEmpty) left.start.byteOffset >= right.start.byteOffset &&
      left.start.byteOffset < right.end.byteOffset
    else left.start.byteOffset < right.end.byteOffset && right.start.byteOffset < left.end.byteOffset
}

/** Immutable read view of all source batches for one document revision. */
class DocumentDecorationSnapshot(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  batches: List<DecorationBatch>,
) {
  val batches: List<DecorationBatch> = Collections.unmodifiableList(ArrayList(batches))
  val decorations: List<SourcedDecoration> = Collections.unmodifiableList(
    this.batches.flatMap { batch ->
      batch.decorations.map { SourcedDecoration(batch.sourceId, batch.sourcePriority, it) }
    },
  )
}
