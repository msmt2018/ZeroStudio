package com.zerostudio.idea.flow.event.editor.interaction

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.EditorViewRevision
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import java.util.Collections

public sealed interface EditorSelectionStateEvent : EditorInteractionEvent

public data class EditorSelection(
  public val anchorByteOffset: Long,
  public val activeByteOffset: Long,
) {
  init {
    require(anchorByteOffset >= 0L && activeByteOffset >= 0L) {
      "Selection byte offsets must be non-negative"
    }
  }

  public val range: TextByteRange
    get() = TextByteRange(
      minOf(anchorByteOffset, activeByteOffset),
      maxOf(anchorByteOffset, activeByteOffset),
    )
}

public class SelectionSetChanged(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  selections: List<EditorSelection>,
) : EditorSelectionStateEvent {
  public val selections: List<EditorSelection> =
    Collections.unmodifiableList(ArrayList(selections))

  init {
    require(this.selections.isNotEmpty()) { "Selection set cannot be empty" }
    require(this.selections.size <= EditorPayloadLimits.MAX_SELECTIONS_PER_INSTANCE) {
      "Selection set exceeds the per-instance limit"
    }
  }
}

public data class SelectionCleared(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
) : EditorSelectionStateEvent
