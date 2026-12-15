package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration

public enum class DocumentStreamLifecycle { OPEN, CLOSING, CLOSED }

public data class DocumentStreamState(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val lastCommittedRevision: DocumentRevision,
  public val lastCommittedSequence: DocumentSequence,
  public val lifecycle: DocumentStreamLifecycle = DocumentStreamLifecycle.OPEN,
  public val activeSubscriberCount: Int = 0,
  public val laggingSubscriberCount: Int = 0,
  public val backpressureCount: Long = 0L,
  public val noSubscriberPublishCount: Long = 0L,
  public val journalFailureCount: Long = 0L,
  public val requiresSnapshotForAllConsumers: Boolean = false,
  public val pendingSubscriberCount: Int = 0,
) {
  init {
    require(activeSubscriberCount >= 0 && laggingSubscriberCount >= 0 && pendingSubscriberCount >= 0)
    require(backpressureCount >= 0L && noSubscriberPublishCount >= 0L && journalFailureCount >= 0L)
    require(laggingSubscriberCount <= activeSubscriberCount)
  }
}
