package com.zerostudio.idea.editor.api.model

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
  val encoding: TextEncoding = TextEncoding.UTF_8,
  val lineEnding: LineEnding = LineEnding.UNKNOWN,
  val hasFinalNewline: Boolean? = null,
  val isReadOnly: Boolean = false,
  val sourceName: String? = null,
)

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
