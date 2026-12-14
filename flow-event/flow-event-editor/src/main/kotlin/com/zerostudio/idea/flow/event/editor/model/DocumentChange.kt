package com.zerostudio.idea.flow.event.editor.model
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.core.api.Event
public data class DocumentChange(public val documentId: DocumentId, public val sequence: DocumentSequence,
 public val transaction: DocumentTransaction) : Event {
 init {
  require(documentId == transaction.documentId) { "Change and transaction document IDs differ" }
  require(sequence.value > 0L) { "Committed document changes start at sequence 1" }
 }
 public val beforeRevision: DocumentRevision get() = transaction.beforeRevision
 public val afterRevision: DocumentRevision get() = transaction.afterRevision
}