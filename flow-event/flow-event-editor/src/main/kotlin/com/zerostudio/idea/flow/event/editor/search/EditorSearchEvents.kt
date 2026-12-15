package com.zerostudio.idea.flow.event.editor.search

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.core.api.Event

public sealed interface EditorSearchEvent : Event

/** Query text is deliberately excluded from event payloads and diagnostics. */
public data class EditorSearchStarted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val queryLength: Int,
  public val isRegex: Boolean,
  public val caseSensitive: Boolean,
) : EditorSearchEvent {
  init { require(queryLength >= 0) }
}

public data class EditorSearchProgress(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val progress: ProgressSnapshot,
  public val matchesFound: Long,
) : EditorSearchEvent {
  init { require(matchesFound >= 0L) }
}

public data class EditorSearchCompleted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val matchCount: Long,
  public val scannedByteCount: Long,
) : EditorSearchEvent {
  init { require(matchCount >= 0L && scannedByteCount >= 0L) }
}

public data class EditorSearchFailed(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val failureCode: FailureCode,
) : EditorSearchEvent

public data class EditorSearchCancelled(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
) : EditorSearchEvent
