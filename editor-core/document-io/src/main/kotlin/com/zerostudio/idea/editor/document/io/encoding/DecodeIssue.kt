package com.zerostudio.idea.editor.document.io.encoding

enum class DecodeIssueKind { MALFORMED_INPUT, UNMAPPABLE_INPUT, REPLACED_INPUT, OPAQUE_BYTES }

data class DecodeIssue(
  val sourceByteOffset: Long,
  val byteLength: Int,
  val kind: DecodeIssueKind,
  val action: String,
) {
  init {
    require(sourceByteOffset >= 0L)
    require(byteLength > 0)
    require(action.isNotBlank())
  }
}