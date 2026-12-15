package com.zerostudio.idea.flow.event.editor.history

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.core.api.Event

public sealed interface EditorHistoryEvent : Event

public data class HistoryStateChanged(
  public val documentId: DocumentId,
  public val revision: DocumentRevision,
  public val canUndo: Boolean,
  public val canRedo: Boolean,
  public val undoDepth: Int,
  public val redoDepth: Int,
) : EditorHistoryEvent {
  init { require(undoDepth >= 0 && redoDepth >= 0) }
}

public enum class HistoryOperation { UNDO, REDO }

public data class HistoryOperationCommitted(
  public val documentId: DocumentId,
  public val transactionId: TransactionId,
  public val operation: HistoryOperation,
  public val beforeRevision: DocumentRevision,
  public val afterRevision: DocumentRevision,
) : EditorHistoryEvent {
  init { require(afterRevision == beforeRevision.next()) }
}

public data class HistoryCheckpointCreated(
  public val documentId: DocumentId,
  public val revision: DocumentRevision,
  public val checkpointId: String,
) : EditorHistoryEvent {
  init { require(checkpointId.isNotBlank()) }
}

public data class HistoryTruncated(
  public val documentId: DocumentId,
  public val oldestAvailableRevision: DocumentRevision,
  public val removedTransactionCount: Long,
) : EditorHistoryEvent {
  init { require(removedTransactionCount >= 0L) }
}
