package com.zerostudio.idea.flow.event.editor.history

import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.editor.api.EditorEventPublisher
import com.zerostudio.idea.flow.event.editor.api.EditorHistoryTopics
import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.model.CommitOrigin
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Publishes explicit undo/redo direction after the corresponding document transaction commits. */
public class UndoRedoCommitBridge(
  private val publisher: EditorEventPublisher,
) {
  public suspend fun publishCommitted(change: DocumentChange, operation: HistoryOperation) {
    require(change.origin == CommitOrigin.UNDO_REDO) {
      "History operation events require an UNDO_REDO document commit"
    }
    publisher.publish(
      topic = EditorHistoryTopics.events,
      event = HistoryOperationCommitted(
        documentId = change.documentId,
        transactionId = change.transactionId,
        operation = operation,
        beforeRevision = change.beforeRevision,
        afterRevision = change.afterRevision,
      ),
      scopeId = DocumentEventScope.forDocument(change.documentId),
      correlationId = CorrelationId(change.transactionId.value),
    )
  }
}
