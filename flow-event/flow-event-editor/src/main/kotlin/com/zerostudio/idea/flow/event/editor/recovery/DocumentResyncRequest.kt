package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration

/** Correlated bounded request for a snapshot that covers a known document stream gap. */
public data class DocumentResyncRequest(
  public val requestId: RequestId,
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val lastAppliedRevision: DocumentRevision,
  public val lastAppliedSequence: DocumentSequence,
  public val minimumRequiredRevision: DocumentRevision,
  public val minimumRequiredSequence: DocumentSequence,
  public val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
) {
  init {
    require(minimumRequiredRevision >= lastAppliedRevision) {
      "Required recovery revision cannot precede the last applied revision"
    }
    require(timeoutMillis > 0L) { "Resync timeout must be positive" }
    require(minimumRequiredSequence >= lastAppliedSequence) {
      "Required recovery sequence cannot precede the last applied sequence"
    }
  }

  public companion object {
    public const val DEFAULT_TIMEOUT_MILLIS: Long = 15_000L
  }
}
