package com.zerostudio.idea.flow.event.editor.interaction

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.EditorViewRevision
import com.zerostudio.idea.flow.event.editor.model.Utf8ByteLength

public data class InputCompositionStarted(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
) : EditorInteractionEvent

public data class InputCompositionUpdated(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val documentRevision: DocumentRevision,
  public val viewRevision: EditorViewRevision,
  public val compositionText: String,
  public val selectionStartUtf16: Int,
  public val selectionEndUtf16: Int,
) : EditorInteractionEvent {
  init {
    require(Utf8ByteLength.count(compositionText) <= MAX_COMPOSITION_BYTES) {
      "IME composition payload exceeds the bounded inline budget"
    }
    require(selectionStartUtf16 >= 0 && selectionEndUtf16 >= selectionStartUtf16)
    require(selectionEndUtf16 <= compositionText.length)
  }

  private companion object {
    const val MAX_COMPOSITION_BYTES = 16L * 1024L
  }
}

public data class InputCompositionCommitted(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val transactionId: String,
  public val resultingRevision: DocumentRevision,
) : EditorInteractionEvent {
  init { require(transactionId.isNotBlank()) }
}

public data class InputCompositionCancelled(
  public val documentId: DocumentId,
  public val editorInstanceId: EditorInstanceId,
  public val viewRevision: EditorViewRevision,
) : EditorInteractionEvent
