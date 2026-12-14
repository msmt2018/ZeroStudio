package com.zerostudio.idea.flow.event.editor.intelligence

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.TransactionId

public data class CodeActionRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val startByte: Long,
  public val endByte: Long,
) : EditorIntelligenceEvent {
  init { require(startByte >= 0L && endByte >= startByte) }
}

public data class CodeActionReceived(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val actionCount: Int,
) : EditorIntelligenceEvent {
  init { require(actionCount >= 0) }
}

public data class CodeActionApplied(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val transactionId: TransactionId,
  public val beforeRevision: DocumentRevision,
  public val resultingRevision: DocumentRevision,
) : EditorIntelligenceEvent {
  init { require(resultingRevision == beforeRevision.next()) }
}
