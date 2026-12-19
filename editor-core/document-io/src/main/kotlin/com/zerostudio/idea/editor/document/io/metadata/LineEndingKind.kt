package com.zerostudio.idea.editor.document.io.metadata

enum class LineEndingKind(val sequence: String) {
  LF("\n"),
  CRLF("\r\n"),
  CR("\r"),
}