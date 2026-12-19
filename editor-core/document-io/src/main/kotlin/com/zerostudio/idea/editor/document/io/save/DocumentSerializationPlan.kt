package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import com.zerostudio.idea.editor.document.io.metadata.LineEndingMap
import java.nio.charset.Charset

data class DocumentSerializationPlan(
  val charset: Charset,
  val bom: com.zerostudio.idea.editor.api.model.TextBom,
  val lineEndingMap: LineEndingMap?,
  val defaultLineEnding: LineEndingKind,
  val insertFinalNewline: Boolean? = null,
  val trimTrailingWhitespace: Boolean = false,
  val maximumPendingWhitespaceChars: Int = 64 * 1024,
  val replaceUnmappable: Boolean = false,
) {
  init { require(maximumPendingWhitespaceChars > 0) }
}