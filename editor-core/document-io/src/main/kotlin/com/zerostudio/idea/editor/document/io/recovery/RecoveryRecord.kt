package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

data class RecoveryRecord(
  val documentId: DocumentId,
  val sourceUri: String,
  val sourceBaseRevision: String?,
  val sequence: Long,
  val transactionId: String,
  val baseVersion: DocumentVersion,
  val resultVersion: DocumentVersion,
  val origin: EditOrigin,
  val edits: List<TextEdit>,
  val isFullReplacement: Boolean = false,
  val fullReplacementCheckpoint: String? = null,
) {
  init {
    require(sourceUri.isNotBlank())
    require(sequence > 0L)
    require(transactionId.isNotBlank())
    require(resultVersion.value == Math.addExact(baseVersion.value, 1L))
    require(edits.isNotEmpty() || isFullReplacement)
    require(!isFullReplacement || fullReplacementCheckpoint != null) {
      "Full-replacement recovery records require a committed checkpoint reference"
    }
  }
}