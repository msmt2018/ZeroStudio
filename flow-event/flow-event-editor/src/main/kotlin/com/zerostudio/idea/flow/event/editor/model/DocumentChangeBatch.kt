package com.zerostudio.idea.flow.event.editor.model

import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import java.util.Collections

/**
 * Ordered transport batch of complete committed transactions.
 *
 * Transaction boundaries are preserved; a batch is not an atomic multi-transaction commit.
 */
public class DocumentChangeBatch(changes: List<DocumentChange>) {
  public val changes: List<DocumentChange> =
    Collections.unmodifiableList(ArrayList(changes))

  public val firstSequence: DocumentSequence
    get() = changes.first().sequence

  public val lastSequence: DocumentSequence
    get() = changes.last().sequence

  public val inlinePayloadBytes: Long
  public val editDescriptorCount: Int
  public val changedRangeCount: Int

  init {
    require(this.changes.isNotEmpty()) { "A document change batch cannot be empty" }
    require(this.changes.size <= EditorPayloadLimits.MAX_CHANGES_PER_BATCH) {
      "Document change batch exceeds the transaction-count budget"
    }

    val first = this.changes.first()
    var expectedSequence = first.sequence
    var expectedRevision = first.beforeRevision
    var inlineBytes = 0L
    var editDescriptorCount = 0
    var changedRangeCount = 0
    val transactionIds = HashSet<com.zerostudio.idea.flow.event.editor.identity.TransactionId>()

    for ((index, change) in this.changes.withIndex()) {
      require(change.documentId == first.documentId) {
        "A batch cannot contain changes from different documents"
      }
      require(change.streamGeneration == first.streamGeneration) {
        "A batch cannot cross document stream generations"
      }
      require(transactionIds.add(change.transactionId)) {
        "A transaction may appear only once in a document change batch"
      }
      require(change.sequence == expectedSequence) {
        "Document change batch contains a sequence gap or out-of-order transaction"
      }
      require(change.beforeRevision == expectedRevision) {
        "Document change batch contains a revision gap or out-of-order transaction"
      }
      if (index < this.changes.lastIndex) expectedSequence = expectedSequence.next()
      expectedRevision = change.afterRevision
      editDescriptorCount = Math.addExact(editDescriptorCount, change.edits.size)
      changedRangeCount = Math.addExact(changedRangeCount, change.changedRangesAfterCommit.size)
      inlineBytes = Math.addExact(inlineBytes, TransactionPayloadBudget.inlineBytes(change.edits))
    }

    require(editDescriptorCount <= EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_BATCH) {
      "Document change batch exceeds the aggregate edit-descriptor budget"
    }
    require(changedRangeCount <= EditorPayloadLimits.MAX_CHANGED_RANGES_PER_BATCH) {
      "Document change batch exceeds the aggregate changed-range budget"
    }
    require(inlineBytes <= EditorPayloadLimits.MAX_INLINE_BATCH_BYTES) {
      "Document change batch exceeds the aggregate inline payload budget"
    }
    inlinePayloadBytes = inlineBytes
    this.editDescriptorCount = editDescriptorCount
    this.changedRangeCount = changedRangeCount
  }
}
