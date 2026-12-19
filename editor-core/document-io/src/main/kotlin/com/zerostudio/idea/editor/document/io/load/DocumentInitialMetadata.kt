package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.EncodingSelectionOrigin
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata

data class DocumentInitialMetadata(
  val resource: DocumentResourceMetadata,
  val encoding: DocumentEncodingState,
  val detectedBom: TextBom,
  val lineEndingCounts: Map<String, Long> = emptyMap(),
  val hasFinalNewline: Boolean? = null,
) {
  fun toDocumentMetadata(readOnly: Boolean): DocumentMetadata = DocumentMetadata(
    encoding = when (encoding.sourceEncoding.canonicalName.uppercase()) {
      "UTF-8" -> if (encoding.sourceBom == TextBom.UTF_8) com.zerostudio.idea.editor.api.model.TextEncoding.UTF_8_BOM else com.zerostudio.idea.editor.api.model.TextEncoding.UTF_8
      "UTF-16LE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_16_LE
      "UTF-16BE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_16_BE
      "UTF-32LE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_32_LE
      "UTF-32BE" -> com.zerostudio.idea.editor.api.model.TextEncoding.UTF_32_BE
      else -> com.zerostudio.idea.editor.api.model.TextEncoding.UNKNOWN
    },
    lineEnding = com.zerostudio.idea.editor.api.model.LineEnding.UNKNOWN,
    hasFinalNewline = hasFinalNewline,
    isReadOnly = readOnly || resource.isReadOnly,
    sourceName = resource.displayName,
    textEncoding = encoding.copy(selectionOrigin = EncodingSelectionOrigin.AUTOMATIC_DETECTION),
  )
}