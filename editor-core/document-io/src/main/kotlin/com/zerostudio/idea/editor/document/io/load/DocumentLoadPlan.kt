package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import com.zerostudio.idea.editor.document.io.api.DocumentInputHandle
import java.io.InputStream
import java.nio.charset.Charset

data class DocumentLoadPlan(
  val source: DocumentSource,
  val input: DocumentInputHandle,
  val charsetId: TextEncodingId,
  val charset: Charset,
  val bom: TextBom,
  val options: DocumentOpenOptions,
  val strictDecoding: Boolean = true,
  val inputStream: InputStream = input.stream,
) {
  init { require(charsetId.canonicalName.isNotBlank()) }
}