package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Lossless, metadata-only facts about committed text mutations.
 *
 * Payloads deliberately omit inserted/deleted text. Consumers request bounded text from the
 * versioned DocumentSnapshot API and must reject results whose documentVersion is stale.
 */
sealed interface EditorTextEvent : EditorDomainEvent {
  data class TransactionCommitted(
    override val documentId: DocumentId,
    override val documentVersion: DocumentVersion,
    val transactionId: String,
    changedRanges: List<TextRange>,
    val editCount: Int,
    val insertedUtf8Bytes: Long,
    val deletedUtf8Bytes: Long,
    val origin: EditOrigin,
    val isFullReplacement: Boolean = false,
  ) : EditorTextEvent {
    val changedRanges: List<TextRange> = Collections.unmodifiableList(
      changedRanges.sortedBy { it.start.byteOffset },
    )

    init {
      require(transactionId.isNotBlank() && transactionId.length <= MAX_TRANSACTION_ID_LENGTH)
      require(editCount > 0)
      require(insertedUtf8Bytes >= 0L && deletedUtf8Bytes >= 0L)
      require(this.changedRanges.isNotEmpty() || isFullReplacement) {
        "A text transaction must include changed ranges or identify a full replacement"
      }
      require(this.changedRanges.zipWithNext().all { (left, right) ->
        left.end.byteOffset <= right.start.byteOffset
      }) { "Changed ranges must be ordered and non-overlapping" }
    }
  }

  enum class EditOrigin {
    KEYBOARD,
    IME,
    PASTE,
    CUT,
    COMMAND,
    FORMATTER,
    COMPLETION,
    WORKSPACE_EDIT,
    UNDO,
    REDO,
    EXTERNAL_RELOAD,
    UNKNOWN,
  }

  companion object {
    const val MAX_TRANSACTION_ID_LENGTH = 128
  }
}
