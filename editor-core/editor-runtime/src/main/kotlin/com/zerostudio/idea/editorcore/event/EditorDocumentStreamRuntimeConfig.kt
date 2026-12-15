package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamConfig

/** Resource limits applied when the runtime opens an Editor document producer. */
public data class EditorDocumentStreamRuntimeConfig(
  public val callbackBufferCapacity: Int = 64,
  public val stream: DocumentStreamConfig = DocumentStreamConfig(),
) {
  init {
    require(callbackBufferCapacity in 1..4_096) {
      "Committed callback buffer capacity must be in 1..4096"
    }
  }
}
