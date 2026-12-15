package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.editor.model.ChangePayloadReference
import com.zerostudio.idea.flow.event.editor.model.CommitOrigin
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.model.TextEditDescriptor
import java.util.Collections

/** Immutable boundary value built from one authoritative editor-api commit callback. */
public class CommittedTransactionInput(
  public val documentId: DocumentId,
  public val projectId: ProjectId?,
  public val streamGeneration: StreamGeneration,
  public val sequence: DocumentSequence,
  public val beforeRevision: DocumentRevision,
  public val afterRevision: DocumentRevision,
  public val transactionId: TransactionId,
  public val operationId: OperationId?,
  public val sourceEditorInstanceId: EditorInstanceId?,
  public val origin: CommitOrigin,
  edits: List<TextEditDescriptor>,
  changedRangesAfterCommit: List<TextByteRange>,
  public val editBatchReference: ChangePayloadReference? = null,
  public val isFullReplacement: Boolean = false,
) {
  public val edits: List<TextEditDescriptor> =
    Collections.unmodifiableList(ArrayList(edits))

  public val changedRangesAfterCommit: List<TextByteRange> =
    Collections.unmodifiableList(ArrayList(changedRangesAfterCommit))
}
