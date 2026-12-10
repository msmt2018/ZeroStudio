package com.zerostudio.idea.editor.api.model

import java.nio.charset.Charset

@JvmInline
value class DocumentId(val value: String) {
  init { require(value.isNotBlank()) }
}

@JvmInline
value class DocumentVersion(val value: Long) {
  init { require(value >= 0L) }
}

@JvmInline
value class TextOffset(val byteOffset: Long) {
  init { require(byteOffset >= 0L) }
}

data class TextRange(val start: TextOffset, val end: TextOffset) {
  init { require(start.byteOffset <= end.byteOffset) }
  val isEmpty: Boolean get() = start == end
  val length: Long get() = end.byteOffset - start.byteOffset
}

data class TextPosition(
  val line: Long,
  val columnUtf16: Int,
) {
  init {
    require(line >= 0L)
    require(columnUtf16 >= 0)
  }
}

data class EditorSelection(
  val anchor: TextOffset,
  val active: TextOffset,
  val isPrimary: Boolean = false,
) {
  val range: TextRange
    get() = if (anchor.byteOffset <= active.byteOffset) TextRange(anchor, active) else TextRange(active, anchor)
  val isCollapsed: Boolean get() = anchor == active
}

data class EditorCursorState(
  val selections: List<EditorSelection>,
  val primarySelectionIndex: Int = selections.indexOfFirst { it.isPrimary }.takeIf { it >= 0 } ?: 0,
) {
  init {
    require(selections.isNotEmpty())
    require(primarySelectionIndex in selections.indices)
    val explicitlyPrimary = selections.indexOfFirst { it.isPrimary }
    require(explicitlyPrimary < 0 || explicitlyPrimary == primarySelectionIndex) {
      "The explicit primary selection must match primarySelectionIndex"
    }
    require(selections.count { it.isPrimary } <= 1) {
      "Only one selection may be marked primary"
    }
  }

  val primary: EditorSelection get() = selections[primarySelectionIndex]
}

enum class EditorMode {
  CODE,
  PLAIN_TEXT,
  LARGE_TEXT,
  READ_ONLY,
}

enum class LineEnding {
  LF,
  CRLF,
  CR,
  MIXED,
  UNKNOWN,
}

enum class TextEncoding {
  UTF_8,
  UTF_8_BOM,
  UTF_16_LE,
  UTF_16_BE,
  UTF_32_LE,
  UTF_32_BE,
  PLATFORM_DEFAULT,
  UNKNOWN,
}

data class DocumentMetadata(
  /** Legacy well-known encoding projection. Use [textEncoding] for extensible charset identity. */
  val encoding: TextEncoding = TextEncoding.UTF_8,
  val lineEnding: LineEnding = LineEnding.UNKNOWN,
  val hasFinalNewline: Boolean? = null,
  val isReadOnly: Boolean = false,
  val sourceName: String? = null,
  /** Full source/output encoding state; supports registered and third-party charsets. */
  val textEncoding: DocumentEncodingState = DocumentEncodingState(
    sourceEncoding = encoding.toEncodingId(),
    outputEncoding = encoding.toEncodingId(),
    sourceBom = encoding.toBom(),
    outputBom = encoding.toBom(),
  ),
)

private fun TextEncoding.toEncodingId(): TextEncodingId = when (this) {
  TextEncoding.UTF_8, TextEncoding.UTF_8_BOM -> TextEncodingId("UTF-8")
  TextEncoding.UTF_16_LE -> TextEncodingId("UTF-16LE")
  TextEncoding.UTF_16_BE -> TextEncodingId("UTF-16BE")
  TextEncoding.UTF_32_LE -> TextEncodingId("UTF-32LE")
  TextEncoding.UTF_32_BE -> TextEncodingId("UTF-32BE")
  TextEncoding.PLATFORM_DEFAULT -> TextEncodingId(Charset.defaultCharset().name())
  TextEncoding.UNKNOWN -> TextEncodingId("UTF-8")
}

private fun TextEncoding.toBom(): TextBom = when (this) {
  TextEncoding.UTF_8_BOM -> TextBom.UTF_8
  TextEncoding.UTF_16_LE -> TextBom.UTF_16_LE
  TextEncoding.UTF_16_BE -> TextBom.UTF_16_BE
  TextEncoding.UTF_32_LE -> TextBom.UTF_32_LE
  TextEncoding.UTF_32_BE -> TextBom.UTF_32_BE
  else -> TextBom.NONE
}

data class EditorViewportState(
  val firstVisibleVisualLine: Long = 0L,
  val lastVisibleVisualLine: Long = 0L,
  val horizontalScrollPx: Float = 0f,
  val verticalScrollPx: Float = 0f,
) {
  init {
    require(firstVisibleVisualLine >= 0L)
    require(lastVisibleVisualLine >= firstVisibleVisualLine)
    require(horizontalScrollPx.isFinite() && horizontalScrollPx >= 0f)
    require(verticalScrollPx.isFinite() && verticalScrollPx >= 0f)
  }
}
