package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public enum class LayoutInvalidationReason {
  DOCUMENT_CHANGE,
  VIEWPORT_CHANGE,
  FONT_METRICS_CHANGE,
  WRAP_CONFIGURATION_CHANGE,
  THEME_METRICS_CHANGE,
  DECORATION_CHANGE,
  EXPLICIT_REFRESH,
}

public data class LayoutInvalidated(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val requestedLayoutRevision: LayoutRevision,
  public val affectedRange: TextByteRange?,
  public val reason: LayoutInvalidationReason,
) : EditorVisualEvent

public data class LayoutCommitted(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val measuredLineCount: Long,
  public val contentWidthPx: Float,
  public val contentHeightPx: Float,
) : EditorVisualEvent {
  init {
    require(measuredLineCount >= 0L)
    require(contentWidthPx.isFinite() && contentWidthPx >= 0f)
    require(contentHeightPx.isFinite() && contentHeightPx >= 0f)
  }
}

public enum class LayoutFailureCode {
  INVALID_METRICS,
  SNAPSHOT_UNAVAILABLE,
  RESOURCE_EXHAUSTED,
  INTERNAL,
}

public data class LayoutFailed(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val layoutRevision: LayoutRevision,
  public val failureCode: LayoutFailureCode,
) : EditorVisualEvent
