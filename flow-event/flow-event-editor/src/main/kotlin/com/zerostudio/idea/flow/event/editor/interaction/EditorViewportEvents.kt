package com.zerostudio.idea.flow.event.editor.interaction

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.EditorViewRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

public data class EditorViewportSnapshot(
  public val firstVisibleLine: Long,
  public val lastVisibleLine: Long,
  public val visibleByteRange: TextByteRange,
  public val horizontalScrollPx: Float,
  public val verticalScrollPx: Float,
) {
  init {
    require(firstVisibleLine >= 0L)
    require(lastVisibleLine >= firstVisibleLine)
    require(horizontalScrollPx.isFinite() && horizontalScrollPx >= 0f)
    require(verticalScrollPx.isFinite() && verticalScrollPx >= 0f)
  }
}

public data class ViewportChanged(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  public val viewport: EditorViewportSnapshot,
) : EditorInteractionEvent

public data class VisibleRangeChanged(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  public val visibleRange: TextByteRange,
) : EditorInteractionEvent

public enum class ScrollPhase { STARTED, IN_PROGRESS, COMPLETED, CANCELLED }

public data class ScrollPhaseChanged(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val viewRevision: EditorViewRevision,
  public val phase: ScrollPhase,
) : EditorInteractionEvent
