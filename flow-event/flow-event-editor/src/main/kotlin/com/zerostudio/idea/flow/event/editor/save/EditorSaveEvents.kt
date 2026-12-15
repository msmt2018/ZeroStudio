package com.zerostudio.idea.flow.event.editor.save

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.core.api.Event

public sealed interface EditorSaveEvent : Event

public data class SaveRequested(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
) : EditorSaveEvent

public data class SaveStarted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
) : EditorSaveEvent

public data class SaveProgress(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
  public val progress: ProgressSnapshot,
) : EditorSaveEvent

public data class SaveCompleted(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val savedRevision: DocumentRevision,
  public val currentRevision: DocumentRevision,
  public val isDirty: Boolean,
) : EditorSaveEvent {
  init {
    require(isDirty == (currentRevision != savedRevision)) {
      "Dirty state must reflect the current and saved revisions"
    }
  }
}

public data class SaveConflict(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
  public val currentExternalRevision: DocumentRevision?,
) : EditorSaveEvent

public data class SaveFailed(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
  public val failureCode: FailureCode,
) : EditorSaveEvent

public data class SaveCancelled(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val targetRevision: DocumentRevision,
) : EditorSaveEvent
