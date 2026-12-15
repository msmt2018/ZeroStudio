package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId

public data class DocumentConsumerCursor(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val revision: DocumentRevision,
  public val sequence: DocumentSequence,
  public val lastTransactionId: TransactionId? = null,
)
