package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.model.DocumentVersion

data class SaveVersionCheckpoint(
  val documentVersion: DocumentVersion,
  val providerRevision: String?,
  val sourceUri: String,
)