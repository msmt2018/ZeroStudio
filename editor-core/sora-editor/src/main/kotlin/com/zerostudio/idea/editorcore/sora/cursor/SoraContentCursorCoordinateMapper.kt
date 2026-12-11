package com.zerostudio.idea.editorcore.sora.cursor

import io.github.rosemoe.sora.text.Content
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset

/**
 * Maps positions in an existing Sora [Content] window to the canonical document byte space.
 *
 * The line-start table must come from the authoritative document snapshot/coordinate index. This
 * class deliberately does not derive global offsets from Sora's 32-bit character indices and does
 * not flatten the document. Only the bounded Sora window is inspected when converting a column.
 *
 * [Content] is borrowed, not owned. Its Sora document version is captured at construction and
 * checked for every mapping operation so edits made behind this mapper cannot produce stale
 * offsets. The owner remains responsible for closing the corresponding document snapshot and for
 * rebuilding this mapper whenever the document version or window changes.
 *
 * Each line start is an absolute UTF-8 byte offset for the corresponding Sora line. Gaps between
 * the UTF-8 end of a line and the next line start represent that line's terminator (LF, CR, or
 * CRLF); positions inside a terminator are intentionally not representable as Sora cursor
 * positions and are rejected by [toSoraPosition].
 */
class SoraContentCursorCoordinateMapper(
  private val content: Content,
  override val documentVersion: DocumentVersion,
  lineStartOffsets: LongArray,
) : SoraCursorCoordinateMapper {

  private val contentVersion: Long = content.documentVersion
  private val lineStarts: LongArray = lineStartOffsets.copyOf()
  private val lineEnds: LongArray

  init {
    require(lineStarts.size == content.lineCount) {
      "One absolute line-start offset is required for every Sora Content line"
    }
    require(lineStarts.isNotEmpty())
    require(lineStarts.all { it >= 0L })
    for (index in 1 until lineStarts.size) {
      require(lineStarts[index] > lineStarts[index - 1]) {
        "Sora line-start offsets must be strictly increasing"
      }
    }

    lineEnds = LongArray(content.lineCount) { line ->
      val text = content.getLineString(line)
      val end = checkedAdd(lineStarts[line], utf8Length(text, text.length))
      if (line + 1 < lineStarts.size) {
        require(end < lineStarts[line + 1]) {
          "Adjacent Sora lines must have a non-empty line-terminator byte range"
        }
      }
      end
    }
  }

  override fun toDocumentOffset(position: SoraCursorPosition): TextOffset {
    checkFresh()
    require(position.line in lineStarts.indices) { "Sora line is outside the mapped window" }

    val line = position.line
    val text = content.getLineString(line)
    val column = position.columnUtf16
    require(column <= text.length) { "Sora column is outside the line" }
    require(isUnicodeScalarBoundary(text, column)) {
      "Sora column splits a UTF-16 surrogate pair"
    }

    val byteColumn = utf8Length(text, column)
    val offset = checkedAdd(lineStarts[line], byteColumn)
    check(offset <= lineEnds[line]) { "Mapped cursor exceeds the Sora line" }
    return TextOffset(offset)
  }

  override fun toSoraPosition(offset: TextOffset): SoraCursorPosition {
    checkFresh()
    val absolute = offset.byteOffset
    val line = greatestLineStartAtOrBefore(absolute)
    require(line >= 0) { "Document offset precedes the mapped Sora window" }
    require(absolute <= lineEnds[line]) {
      "Document offset falls outside line text (for example, inside a line terminator)"
    }

    val byteColumn = absolute - lineStarts[line]
    val text = content.getLineString(line)
    val utf16Column = utf16ColumnAtUtf8ByteOffset(text, byteColumn)
    return SoraCursorPosition(line, utf16Column)
  }

  private fun checkFresh() {
    check(content.documentVersion == contentVersion) {
      "Sora Content changed after its coordinate mapper was created"
    }
  }

  private fun greatestLineStartAtOrBefore(offset: Long): Int {
    var low = 0
    var high = lineStarts.lastIndex
    var result = -1
    while (low <= high) {
      val middle = (low + high) ushr 1
      if (lineStarts[middle] <= offset) {
        result = middle
        low = middle + 1
      } else {
        high = middle - 1
      }
    }
    return result
  }

  private fun utf16ColumnAtUtf8ByteOffset(text: String, byteOffset: Long): Int {
    require(byteOffset >= 0L)
    var byteCount = 0L
    var utf16Column = 0
    var index = 0
    while (index < text.length) {
      if (byteCount == byteOffset) return utf16Column

      val first = text[index]
      val codePoint: Int
      val utf16Width: Int
      when {
        Character.isHighSurrogate(first) -> {
          require(index + 1 < text.length && Character.isLowSurrogate(text[index + 1])) {
            "Sora Content contains an unpaired high surrogate"
          }
          codePoint = Character.toCodePoint(first, text[index + 1])
          utf16Width = 2
        }
        Character.isLowSurrogate(first) -> {
          throw IllegalArgumentException("Sora Content contains an unpaired low surrogate")
        }
        else -> {
          codePoint = first.code
          utf16Width = 1
        }
      }

      val width = utf8Width(codePoint)
      if (byteCount + width > byteOffset) {
        throw IllegalArgumentException("Document offset splits a UTF-8 encoded Unicode scalar")
      }
      byteCount += width
      utf16Column += utf16Width
      index += utf16Width
    }

    require(byteCount == byteOffset) { "Document offset exceeds the Sora line" }
    return utf16Column
  }

  private fun isUnicodeScalarBoundary(text: String, column: Int): Boolean {
    if (column == 0 || column == text.length) return true
    return !(Character.isHighSurrogate(text[column - 1]) &&
      Character.isLowSurrogate(text[column]))
  }

  private fun utf8Length(text: String, endExclusive: Int): Long {
    require(endExclusive in 0..text.length)
    require(isUnicodeScalarBoundary(text, endExclusive)) { "UTF-16 limit splits a surrogate pair" }
    var bytes = 0L
    var index = 0
    while (index < endExclusive) {
      val first = text[index]
      val codePoint: Int
      val width: Int
      when {
        Character.isHighSurrogate(first) -> {
          require(index + 1 < endExclusive && Character.isLowSurrogate(text[index + 1])) {
            "Sora Content contains an unpaired high surrogate"
          }
          codePoint = Character.toCodePoint(first, text[index + 1])
          width = 2
        }
        Character.isLowSurrogate(first) -> {
          throw IllegalArgumentException("Sora Content contains an unpaired low surrogate")
        }
        else -> {
          codePoint = first.code
          width = 1
        }
      }
      bytes = checkedAdd(bytes, utf8Width(codePoint).toLong())
      index += width
    }
    return bytes
  }

  private fun utf8Width(codePoint: Int): Int = when {
    codePoint <= 0x7f -> 1
    codePoint <= 0x7ff -> 2
    codePoint <= 0xffff -> 3
    else -> 4
  }

  private fun checkedAdd(left: Long, right: Long): Long {
    require(right >= 0L && left <= Long.MAX_VALUE - right) {
      "UTF-8 document offset overflow"
    }
    return left + right
  }
}
