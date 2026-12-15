package com.zerostudio.idea.flow.event.editor.intelligence

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision

/** Versioned facts for cancellable code-intelligence requests and their terminal results. */
public sealed interface EditorIntelligenceEvent : Event

public data class IntelligenceRequestCancelled(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
) : EditorIntelligenceEvent

public data class IntelligenceRequestFailed(
  public val documentId: DocumentId,
  public val requestId: RequestId,
  public val documentRevision: DocumentRevision,
  public val failureCode: FailureCode,
) : EditorIntelligenceEvent
