package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId

/** Immutable destructive-redecode request; host must confirm and atomically swap. */
data class SourceReDecodePlan(
  val source: DocumentSource,
  val targetEncoding: TextEncodingId,
  val targetBom: TextBom,
  val expectedDocumentVersion: DocumentVersion,
  val openOptions: DocumentOpenOptions,
) {
  init { require(targetEncoding.canonicalName.isNotBlank()) }
}