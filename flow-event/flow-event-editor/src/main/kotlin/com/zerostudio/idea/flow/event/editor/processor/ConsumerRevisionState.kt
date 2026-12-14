package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId

/** Last successfully applied position of one document consumer projection. */
public data class ConsumerRevisionState(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val revision: DocumentRevision,
  public val sequence: DocumentSequence,
  public val syncState: ConsumerSyncState = ConsumerSyncState.SYNCHRONIZED,
  public val lastTransactionId: TransactionId? = null,
)

public enum class ConsumerSyncState {
  SYNCHRONIZED,
  GAP_DETECTED,
  PAUSED,
  OUT_OF_SYNC,
}
