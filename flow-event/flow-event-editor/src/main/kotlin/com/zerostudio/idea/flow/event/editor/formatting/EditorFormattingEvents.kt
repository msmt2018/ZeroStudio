package com.zerostudio.idea.flow.event.editor.formatting

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.core.api.Event

public sealed interface EditorFormattingEvent : Event

public data class FormattingRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val expectedRevision: DocumentRevision,
  public val range: TextByteRange?,
) : EditorFormattingEvent

public data class FormattingCommitted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val transactionId: TransactionId,
  public val beforeRevision: DocumentRevision,
  public val afterRevision: DocumentRevision,
) : EditorFormattingEvent {
  init { require(afterRevision == beforeRevision.next()) }
}

public data class FormattingRejected(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val expectedRevision: DocumentRevision,
  public val failureCode: FailureCode,
) : EditorFormattingEvent
