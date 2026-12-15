package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** Version-fenced outcome of rebasing provider decorations after an authoritative document edit. */
class DecorationInvalidation(
  val documentId: DocumentId,
  val previousVersion: DocumentVersion,
  val newVersion: DocumentVersion,
  dirtyRanges: List<TextRange>,
  val retainedDecorationCount: Int,
  val invalidatedDecorationCount: Int,
  sourcesRequiringRefresh: Set<String>,
) {
  val dirtyRanges: List<TextRange> =
    Collections.unmodifiableList(ArrayList(dirtyRanges))
  val sourcesRequiringRefresh: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(sourcesRequiringRefresh))
}

/**
 * Applies exact committed edit mappings to the decoration store.
 *
 * The coordinator emits canonical UTF-8 dirty ranges only. It does not convert them to pixels,
 * invoke Compose, schedule frames, or synthesize an edit mapping from changedRanges alone.
 */
class DecorationInvalidationCoordinator(
  private val store: DecorationStore,
  private val transformer: DecorationRangeTransformer = DecorationRangeTransformer(),
) {
  fun onCommittedEdit(batch: DecorationEditBatch): DecorationInvalidation {
    require(batch.documentId == store.documentId) {
      "Decoration invalidation belongs to a different document"
    }
    val summary = store.advanceVersion(batch, transformer)
    return DecorationInvalidation(
      documentId = batch.documentId,
      previousVersion = batch.previousVersion,
      newVersion = batch.newVersion,
      dirtyRanges = DecorationMerger.coalesceRanges(batch.edits.map { it.newRange }),
      retainedDecorationCount = summary.retainedDecorationCount,
      invalidatedDecorationCount = summary.invalidatedDecorationCount,
      sourcesRequiringRefresh = summary.sourcesRequiringRefresh,
    )
  }
}
