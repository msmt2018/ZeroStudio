package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorInstanceId
import java.util.Collections

/**
 * Immutable, authoritative record of one committed document transaction.
 *
 * [edits] use the transaction's base-revision UTF-8 byte coordinates.
 * [changedRangesAfterCommit] use the resulting document version's UTF-8 byte coordinates.
 * A history navigation may be represented as a full replacement when the storage engine cannot
 * expose a bounded inverse edit set.
 */
public class CommittedDocumentTransaction(
  public val documentId: DocumentId,
  public val transactionId: String,
  public val previousVersion: DocumentVersion,
  public val newVersion: DocumentVersion,
  public val origin: EditOrigin,
  edits: List<TextEdit>,
  changedRangesAfterCommit: List<com.zerostudio.idea.editor.api.model.TextRange>,
  public val operationId: String? = null,
  public val sourceEditorInstanceId: EditorInstanceId? = null,
  public val isFullReplacement: Boolean = false,
) {
  public val edits: List<TextEdit> =
    Collections.unmodifiableList(ArrayList(edits))

  public val changedRangesAfterCommit:
    List<com.zerostudio.idea.editor.api.model.TextRange> =
    Collections.unmodifiableList(ArrayList(changedRangesAfterCommit))

  init {
    require(documentId.value.isNotBlank() && documentId.value.length <= 256)
    require(transactionId.isNotBlank() && transactionId.length <= 256)
    require(newVersion.value == Math.addExact(previousVersion.value, 1L)) {
      "A committed transaction must advance exactly one document version"
    }
    require(operationId == null || (operationId.isNotBlank() && operationId.length <= 256))
    require(sourceEditorInstanceId == null || (sourceEditorInstanceId.value.isNotBlank() && sourceEditorInstanceId.value.length <= 256))
    require(this.edits.isNotEmpty() || isFullReplacement) {
      "A committed transaction requires edits or an explicit full replacement"
    }
    require(this.changedRangesAfterCommit.isNotEmpty() || isFullReplacement) {
      "A committed transaction requires changed ranges or an explicit full replacement"
    }
    for (index in 1 until this.changedRangesAfterCommit.size) {
      require(
        this.changedRangesAfterCommit[index - 1].end.byteOffset <=
          this.changedRangesAfterCommit[index].start.byteOffset,
      ) { "Post-commit changed ranges must be sorted and non-overlapping" }
    }
  }
}

/** Listener registration for authoritative post-commit transaction records. */
public interface CommittedDocumentTransactionSubscription : AutoCloseable

/** Invoked after the committed document version is visible and outside the mutation lock. */
public fun interface CommittedDocumentTransactionListener {
  public fun onTransactionCommitted(transaction: CommittedDocumentTransaction)
}
