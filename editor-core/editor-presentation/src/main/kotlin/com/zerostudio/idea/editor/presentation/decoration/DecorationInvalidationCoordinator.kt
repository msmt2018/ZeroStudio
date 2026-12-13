package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.model.DocumentId

/**
 * Applies committed edit mappings to all stored provider batches using optimistic revision
 * advancement. A stale event or concurrent provider update is rejected without partial mutation.
 */
class DecorationInvalidationCoordinator(
  private val store: DecorationStore,
  private val transformer: DecorationRangeTransformer = DecorationRangeTransformer(),
) {
  fun onDocumentEdited(edits: DecorationEditBatch): Boolean {
    val current = store.snapshot(edits.documentId) ?: return false
    if (current.documentVersion != edits.fromVersion) return false
    val rebased = current.batches.mapNotNull { transformer.transform(it, edits) }
    return store.advanceDocument(
      documentId = edits.documentId,
      expectedVersion = edits.fromVersion,
      targetVersion = edits.toVersion,
      batches = rebased,
    )
  }

  fun removeDocument(documentId: DocumentId): Boolean = store.removeDocument(documentId)
}
