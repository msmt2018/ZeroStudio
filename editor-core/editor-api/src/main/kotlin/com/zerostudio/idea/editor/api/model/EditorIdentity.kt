package com.zerostudio.idea.editor.api.model

import java.net.URI

@JvmInline
value class WorkspaceId(val value: String)

@JvmInline
value class EditorInstanceId(val value: String)

@JvmInline
value class EditorUri(val value: URI)

enum class OffsetEncoding {
  UTF_8_BYTES,
  UTF_16_CODE_UNITS,
}

enum class CoordinateSpace {
  DOCUMENT_BYTE_OFFSET,
  LOGICAL_UTF16_POSITION,
  VISUAL_LINE_PIXEL,
}
