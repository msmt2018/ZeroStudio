package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.document.io.api.DocumentIoProgress
import com.zerostudio.idea.editor.document.io.api.DocumentIoStage

data class DocumentLoadProgress(
  val stage: DocumentIoStage,
  val bytesRead: Long,
  val totalBytes: Long?,
  val decodedCharacters: Long,
) {
  init {
    require(bytesRead >= 0L && decodedCharacters >= 0L)
    require(totalBytes == null || totalBytes >= 0L)
  }
  fun asOperationProgress(operationId: String) =
    DocumentIoProgress(operationId, stage, bytesRead, totalBytes)
}