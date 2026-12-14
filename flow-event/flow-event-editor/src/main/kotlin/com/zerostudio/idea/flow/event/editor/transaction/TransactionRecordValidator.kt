package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.ChangePayloadReference
import com.zerostudio.idea.flow.event.editor.model.ContentType
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.model.TransactionPayloadBudget

/** Validates committed transaction metadata before it is admitted to an event stream. */
public object TransactionRecordValidator {
  public fun validate(input: CommittedTransactionInput) {
    require(input.afterRevision == input.beforeRevision.next()) {
      "A committed transaction must advance exactly one document revision"
    }
    require(input.sequence.value > 0L) {
      "Committed document changes must use a positive document sequence"
    }
    require(!(input.edits.isNotEmpty() && input.editBatchReference != null)) {
      "Inline edits and an edit-batch reference are mutually exclusive"
    }
    require(input.edits.isNotEmpty() || input.editBatchReference != null || input.isFullReplacement) {
      "A committed transaction requires inline edits, an edit-batch reference or full replacement"
    }
    require(input.editBatchReference == null ||
      input.editBatchReference.contentType == ContentType.EDIT_BATCH) {
      "Edit batch reference must use EDIT_BATCH content type"
    }
    require(input.changedRangesAfterCommit.isNotEmpty() || input.isFullReplacement) {
      "A committed transaction requires changed ranges or full replacement"
    }
    require(input.changedRangesAfterCommit.size <= EditorPayloadLimits.MAX_CHANGED_RANGES_PER_CHANGE) {
      "Too many inline changed ranges; use a full-replacement snapshot transition"
    }
    TransactionOrdering.requireBaseRevisionOrder(input.edits)
    TransactionOrdering.requireCommittedRangeOrder(input.changedRangesAfterCommit)
    TransactionPayloadBudget.requireWithinTransactionBudget(input.edits)
  }

  public fun validateEditBatchReference(reference: ChangePayloadReference?) {
    require(reference == null || reference.contentType == ContentType.EDIT_BATCH) {
      "Edit batch reference must use EDIT_BATCH content type"
    }
  }
}
