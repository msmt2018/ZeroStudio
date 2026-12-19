package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.EditorDocument

data class DocumentLoadResult(
  val document: EditorDocument,
  val metadata: DocumentInitialMetadata,
  val sourceBytesRead: Long,
  val decodedCharacters: Long,
)