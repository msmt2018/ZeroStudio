package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Maps a committed editor transaction into the immutable Flow Event protocol payload. */
public object CommittedTransactionMapper {
  public fun map(input: CommittedTransactionInput): DocumentChange {
    TransactionRecordValidator.validate(input)
    return DocumentChange(
      documentId = input.documentId,
      projectId = input.projectId,
      streamGeneration = input.streamGeneration,
      sequence = input.sequence,
      beforeRevision = input.beforeRevision,
      afterRevision = input.afterRevision,
      transactionId = input.transactionId,
      operationId = input.operationId,
      sourceEditorInstanceId = input.sourceEditorInstanceId,
      origin = input.origin,
      edits = input.edits,
      changedRangesAfterCommit = input.changedRangesAfterCommit,
      editBatchReference = input.editBatchReference,
      isFullReplacement = input.isFullReplacement,
    )
  }
}
