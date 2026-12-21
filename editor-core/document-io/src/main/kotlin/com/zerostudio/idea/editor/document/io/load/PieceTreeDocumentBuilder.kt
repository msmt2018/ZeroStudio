package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import java.nio.charset.Charset
import x.github.module.piecetable.common.EndOfLine

class PieceTreeDocumentBuilder(
  charset: Charset,
  defaultEol: EndOfLine = EndOfLine.LF,
) {
  private val builder = PieceTreeDocumentBuffer.Companion.Builder(charset, defaultEol)
  private var completed = false

  fun appendDecodedChunk(text: CharSequence) {
    check(!completed) { "Document builder is finalized" }
    builder.appendChunk(text)
  }

  fun build(): PieceTreeDocumentBuffer {
    check(!completed) { "Document builder is finalized" }
    completed = true
    return builder.build()
  }
}
