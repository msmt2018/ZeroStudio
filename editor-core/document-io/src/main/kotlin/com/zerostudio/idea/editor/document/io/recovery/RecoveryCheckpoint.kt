package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

data class RecoveryCheckpoint(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val sourceUri: String,
  val sourceBaseRevision: String?,
  val journalSequence: Long,
  val contentPath: String,
  val contentBytes: Long,
  val sha256: String,
  val charsetName: String,
  val bomName: String,
  val hasFinalNewline: Boolean?,
  val lineTerminatorCount: Long,
  val lineEndingPackedBytes: ByteArray,
  val outputCharsetName: String = charsetName,
  val outputBomName: String = bomName,
  val preserveMixedLineEndings: Boolean = true,
) {
  init {
    require(sourceUri.isNotBlank())
    require(journalSequence >= 0L && contentBytes >= 0L && lineTerminatorCount >= 0L)
    require(contentPath.isNotBlank() && sha256.isNotBlank() && charsetName.isNotBlank() && outputCharsetName.isNotBlank())
    require(lineEndingPackedBytes.size.toLong() == (lineTerminatorCount + 3L) / 4L)
  }
}