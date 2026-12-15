package com.zerostudio.idea.flow.event.editor.search

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.core.api.Event

/** Replace facts describe a committed document transaction, never an uncommitted preview. */
public data class ReplaceTransactionCommitted(
  public val documentId: DocumentId,
  public val transactionId: TransactionId,
  public val beforeRevision: DocumentRevision,
  public val afterRevision: DocumentRevision,
  public val replacedMatchCount: Long,
) : Event {
  init {
    require(afterRevision == beforeRevision.next())
    require(replacedMatchCount >= 0L)
  }
}
