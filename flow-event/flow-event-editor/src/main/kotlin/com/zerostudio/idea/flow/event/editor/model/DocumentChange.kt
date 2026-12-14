package com.zerostudio.idea.flow.event.editor.model

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import java.util.Collections

/**
 * One authoritative, post-commit content transition.
 *
 * All edits are expressed against [beforeRevision]. The payload contains bounded immutable edit
 * descriptors, never a full document snapshot or mutable document storage object.
 */
public class DocumentChange(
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
  public val isFullReplacement: Boolean = false,
) : Event {
  public val edits: List<TextEditDescriptor> =
    Collections.unmodifiableList(ArrayList(edits))

  public val changedRangesAfterCommit: List<TextByteRange> =
    Collections.unmodifiableList(ArrayList(changedRangesAfterCommit))

  init {
    require(afterRevision == beforeRevision.next()) {
      "A committed transaction must advance exactly one document revision"
    }
    require(sequence.value > 0L) {
      "Committed document changes must use a positive document sequence"
    }
    require(this.edits.isNotEmpty() || isFullReplacement) {
      "A document change must contain edits or identify a full replacement"
    }
    require(this.changedRangesAfterCommit.isNotEmpty() || isFullReplacement) {
      "A document change must contain committed ranges or identify a full replacement"
    }

    for (index in 1 until this.edits.size) {
      val previous = this.edits[index - 1].range
      val current = this.edits[index].range
      require(previous.endExclusive <= current.start) {
        "Transaction edits must be sorted and non-overlapping in base-revision coordinates"
      }
      require(previous.start != current.start || (!previous.isEmpty && !current.isEmpty)) {
        "Edits sharing a start offset are ambiguous"
      }
    }

    for (index in 1 until this.changedRangesAfterCommit.size) {
      val previous = this.changedRangesAfterCommit[index - 1]
      val current = this.changedRangesAfterCommit[index]
      require(previous.endExclusive <= current.start) {
        "Committed changed ranges must be sorted and non-overlapping"
      }
    }
  }
}
