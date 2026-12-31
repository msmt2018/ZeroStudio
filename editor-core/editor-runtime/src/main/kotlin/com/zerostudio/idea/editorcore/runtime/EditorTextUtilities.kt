package com.zerostudio.idea.editorcore.runtime

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.LineEnding
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException

/**
 * Bounded UTF-8 / UTF-16 scalar and line helpers shared by session commands and input handlers.
 * Never flattens a complete document into a String.
 */
internal object EditorTextUtilities {
  const val BOUNDED_WINDOW_BYTES = 4 * 1024

  /** Normalizes line breaks inside inserted text to match the target document's line ending. */
  fun normalizeLineEndings(text: String, lineEnding: LineEnding): String {
    if (text.isEmpty() || ('\n' !in text && '\r' !in text)) return text
    val target = when (lineEnding) {
      LineEnding.CRLF -> "\r\n"
      LineEnding.CR -> "\r"
      LineEnding.LF, LineEnding.MIXED, LineEnding.UNKNOWN -> "\n"
    }
    val out = StringBuilder(text.length + 8)
    var index = 0
    while (index < text.length) {
      val ch = text[index]
      when (ch) {
        '\r' -> {
          if (index + 1 < text.length && text[index + 1] == '\n') index++
          out.append(target)
        }
        '\n' -> out.append(target)
        else -> out.append(ch)
      }
      index++
    }
    return out.toString()
  }

  /** Rejects unpaired UTF-16 surrogates before submitting text into a document transaction. */
  fun requireWellFormedUtf16(text: String) {
    var index = 0
    while (index < text.length) {
      val current = text[index]
      when {
        current.isHighSurrogate() -> {
          require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            "Text contains an unpaired UTF-16 high surrogate"
          }
          index += 2
        }
        current.isLowSurrogate() -> throw IllegalArgumentException(
          "Text contains an unpaired UTF-16 low surrogate",
        )
        else -> index++
      }
    }
  }

  fun utf8ByteLength(text: String): Long {
    var bytes = 0L
    var index = 0
    while (index < text.length) {
      val first = text[index]
      val codePoint = when {
        first.isHighSurrogate() -> {
          require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            "Text contains an unpaired UTF-16 high surrogate"
          }
          Character.toCodePoint(first, text[index + 1])
        }
        first.isLowSurrogate() -> throw IllegalArgumentException(
          "Text contains an unpaired UTF-16 low surrogate",
        )
        else -> first.code
      }
      bytes = Math.addExact(
        bytes,
        when {
          codePoint <= 0x7F -> 1L
          codePoint <= 0x7FF -> 2L
          codePoint <= 0xFFFF -> 3L
          else -> 4L
        },
      )
      index += if (codePoint > 0xFFFF) 2 else 1
    }
    return bytes
  }

  /**
   * Clamps [requested] into `[0, snapshot.byteLength]` and steps backward at most 3 bytes to the
   * nearest valid UTF-8 scalar & line-terminator boundary.
   */
  suspend fun clampToValidBoundary(
    snapshot: DocumentSnapshot,
    requested: Long,
  ): TextOffset {
    var candidate = requested.coerceIn(0L, snapshot.byteLength)
    val min = (candidate - 4L).coerceAtLeast(0L)
    while (candidate >= min) {
      if (isValidBoundary(snapshot, candidate)) return TextOffset(candidate)
      if (candidate == 0L) break
      candidate--
    }
    return TextOffset(0L)
  }

  suspend fun isValidBoundary(snapshot: DocumentSnapshot, byteOffset: Long): Boolean {
    if (byteOffset !in 0L..snapshot.byteLength) return false
    return try {
      snapshot.coordinateAt(TextOffset(byteOffset), TextCoordinateEncoding.UTF8)
      true
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: IllegalArgumentException) {
      false
    }
  }

  /** Returns the byte offset immediately before [offset], never splitting UTF-8 scalars or CRLF. */
  suspend fun previousBoundary(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val end = offset.byteOffset.coerceIn(0L, snapshot.byteLength)
    if (end == 0L) return TextOffset(0L)
    val windowStart = clampToValidBoundary(snapshot, (end - 64L).coerceAtLeast(0L))
    val range = TextRange(windowStart, TextOffset(end))
    val chunk = snapshot.read(range, 128)
    if (chunk.text.isEmpty()) return TextOffset(0L)
    val text = chunk.text
    val stepBytes = if (text.length >= 2 && text[text.length - 2] == '\r' && text[text.length - 1] == '\n') {
      2L
    } else {
      val codePoint = Character.codePointBefore(text, text.length)
      utf8Width(codePoint).toLong()
    }
    return TextOffset((end - stepBytes).coerceAtLeast(0L))
  }

  /** Returns the byte offset immediately after [offset], never splitting UTF-8 scalars or CRLF. */
  suspend fun nextBoundary(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val start = offset.byteOffset.coerceIn(0L, snapshot.byteLength)
    if (start >= snapshot.byteLength) return TextOffset(snapshot.byteLength)
    val requestedEnd = minOf(snapshot.byteLength, start + 64L)
    val chunk = snapshot.read(TextRange(TextOffset(start), TextOffset(requestedEnd)), 64)
    if (chunk.text.isEmpty()) return TextOffset(snapshot.byteLength)
    val text = chunk.text
    val stepBytes = if (text.length >= 2 && text[0] == '\r' && text[1] == '\n') {
      2L
    } else {
      val codePoint = Character.codePointAt(text, 0)
      utf8Width(codePoint).toLong()
    }
    return TextOffset((start + stepBytes).coerceAtMost(snapshot.byteLength))
  }

  /** Returns the start byte offset of the logical line containing [offset]. */
  suspend fun lineStartOffset(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val coordinate = snapshot.coordinateAt(offset, TextCoordinateEncoding.UTF8)
    return snapshot.offsetAt(TextCoordinate(coordinate.line, 0L, TextCoordinateEncoding.UTF8))
  }

  /** Returns the content end byte offset (excluding line terminator) of the logical line containing [offset]. */
  suspend fun lineEndOffset(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val coordinate = snapshot.coordinateAt(offset, TextCoordinateEncoding.UTF8)
    val lineStart = snapshot.offsetAt(TextCoordinate(coordinate.line, 0L, TextCoordinateEncoding.UTF8))
    val nextLineStart = if (coordinate.line + 1L < snapshot.lineCount) {
      snapshot.offsetAt(TextCoordinate(coordinate.line + 1L, 0L, TextCoordinateEncoding.UTF8))
    } else {
      TextOffset(snapshot.byteLength)
    }
    if (nextLineStart.byteOffset <= lineStart.byteOffset) return lineStart
    val terminatorCheckStart = clampToValidBoundary(
      snapshot,
      (nextLineStart.byteOffset - 4L).coerceAtLeast(lineStart.byteOffset),
    )
    val tail = snapshot.read(TextRange(terminatorCheckStart, nextLineStart), 8).text
    val stripBytes = when {
      tail.endsWith("\r\n") -> 2L
      tail.endsWith("\n") || tail.endsWith("\r") -> 1L
      else -> 0L
    }
    return TextOffset((nextLineStart.byteOffset - stripBytes).coerceAtLeast(lineStart.byteOffset))
  }

  /** Computes word range around [offset] inside a bounded window. */
  suspend fun wordRangeAt(snapshot: DocumentSnapshot, offset: TextOffset): TextRange? {
    if (snapshot.byteLength == 0L) return null
    val caret = clampToValidBoundary(snapshot, offset.byteOffset)
    val windowStart = clampToValidBoundary(snapshot, (caret.byteOffset - 256L).coerceAtLeast(0L))
    var windowEndByte = (caret.byteOffset + 256L).coerceAtMost(snapshot.byteLength)
    while (windowEndByte < snapshot.byteLength && !isValidBoundary(snapshot, windowEndByte)) {
      windowEndByte++
    }
    val windowEnd = TextOffset(windowEndByte)
    if (windowEnd.byteOffset <= windowStart.byteOffset) return null

    val chunk = snapshot.read(TextRange(windowStart, windowEnd), 1024)
    if (chunk.text.isEmpty()) return null
    val localUtf16 = byteOffsetToUtf16Index(chunk.text, caret.byteOffset - chunk.range.start.byteOffset)
      ?: return null

    var start = localUtf16
    var end = localUtf16
    if (start == chunk.text.length || !isWordCodePoint(Character.codePointAt(chunk.text, start))) {
      if (start > 0 && isWordCodePoint(Character.codePointBefore(chunk.text, start))) {
        end = start
      } else {
        return null
      }
    } else {
      end += Character.charCount(Character.codePointAt(chunk.text, end))
    }
    while (start > 0) {
      val cp = Character.codePointBefore(chunk.text, start)
      if (!isWordCodePoint(cp)) break
      start -= Character.charCount(cp)
    }
    while (end < chunk.text.length) {
      val cp = Character.codePointAt(chunk.text, end)
      if (!isWordCodePoint(cp)) break
      end += Character.charCount(cp)
    }
    val startByte = chunk.range.start.byteOffset + utf8ByteLength(chunk.text.substring(0, start))
    val endByte = chunk.range.start.byteOffset + utf8ByteLength(chunk.text.substring(0, end))
    return TextRange(TextOffset(startByte), TextOffset(endByte))
  }

  /** Moves backward by one word within a bounded window. */
  suspend fun wordLeft(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val caret = clampToValidBoundary(snapshot, offset.byteOffset)
    if (caret.byteOffset == 0L) return TextOffset(0L)
    val windowStart = clampToValidBoundary(snapshot, (caret.byteOffset - 512L).coerceAtLeast(0L))
    val chunk = snapshot.read(TextRange(windowStart, caret), 1024)
    if (chunk.text.isEmpty()) return TextOffset(0L)
    val text = chunk.text
    var index = text.length
    while (index > 0) {
      val cp = Character.codePointBefore(text, index)
      if (!Character.isWhitespace(cp)) break
      index -= Character.charCount(cp)
    }
    if (index > 0) {
      val wordMode = isWordCodePoint(Character.codePointBefore(text, index))
      while (index > 0) {
        val cp = Character.codePointBefore(text, index)
        if (Character.isWhitespace(cp) || isWordCodePoint(cp) != wordMode) break
        index -= Character.charCount(cp)
      }
    }
    return TextOffset(chunk.range.start.byteOffset + utf8ByteLength(text.substring(0, index)))
  }

  /** Moves forward by one word within a bounded window. */
  suspend fun wordRight(snapshot: DocumentSnapshot, offset: TextOffset): TextOffset {
    val caret = clampToValidBoundary(snapshot, offset.byteOffset)
    if (caret.byteOffset >= snapshot.byteLength) return TextOffset(snapshot.byteLength)
    var windowEnd = (caret.byteOffset + 512L).coerceAtMost(snapshot.byteLength)
    while (windowEnd < snapshot.byteLength && !isValidBoundary(snapshot, windowEnd)) windowEnd++
    val chunk = snapshot.read(TextRange(caret, TextOffset(windowEnd)), 1024)
    if (chunk.text.isEmpty()) return TextOffset(snapshot.byteLength)
    val text = chunk.text
    var index = 0
    if (index < text.length) {
      val first = Character.codePointAt(text, index)
      if (!Character.isWhitespace(first)) {
        val wordMode = isWordCodePoint(first)
        while (index < text.length) {
          val cp = Character.codePointAt(text, index)
          if (Character.isWhitespace(cp) || isWordCodePoint(cp) != wordMode) break
          index += Character.charCount(cp)
        }
      }
    }
    while (index < text.length) {
      val cp = Character.codePointAt(text, index)
      if (!Character.isWhitespace(cp)) break
      index += Character.charCount(cp)
    }
    return TextOffset(chunk.range.start.byteOffset + utf8ByteLength(text.substring(0, index)))
  }

  /** Reads leading horizontal whitespace (spaces/tabs) of the logical line containing [offset]. */
  suspend fun leadingIndentation(snapshot: DocumentSnapshot, offset: TextOffset): String {
    val lineStart = lineStartOffset(snapshot, offset)
    val lineEnd = lineEndOffset(snapshot, offset)
    if (lineEnd.byteOffset <= lineStart.byteOffset) return ""
    val readEnd = minOf(lineEnd.byteOffset, lineStart.byteOffset + 256L)
    val alignedEnd = clampToValidBoundary(snapshot, readEnd)
    val chunk = snapshot.read(TextRange(lineStart, alignedEnd), 256).text
    val indent = StringBuilder()
    for (ch in chunk) {
      if (ch == ' ' || ch == '\t') indent.append(ch) else break
    }
    return indent.toString()
  }

  /** Steps back or forward [utf16Units] code units from [offset] within a bounded window. */
  suspend fun offsetByUtf16Units(
    snapshot: DocumentSnapshot,
    offset: TextOffset,
    utf16Delta: Int,
  ): TextOffset {
    if (utf16Delta == 0) return offset
    val base = offset.byteOffset.coerceIn(0L, snapshot.byteLength)
    return if (utf16Delta < 0) {
      val targetUnits = -utf16Delta
      val maxBytes = minOf(base, Math.multiplyExact(targetUnits.toLong(), 4L) + 4L)
      val windowStart = clampToValidBoundary(snapshot, (base - maxBytes).coerceAtLeast(0L))
      val chunk = snapshot.read(TextRange(windowStart, TextOffset(base)), maxBytes.toInt().coerceAtLeast(1))
      var index = chunk.text.length
      var remaining = targetUnits
      while (index > 0 && remaining > 0) {
        val cp = Character.codePointBefore(chunk.text, index)
        val width = Character.charCount(cp)
        index -= width
        remaining -= width
      }
      TextOffset(chunk.range.start.byteOffset + utf8ByteLength(chunk.text.substring(0, index)))
    } else {
      val maxBytes = minOf(snapshot.byteLength - base, Math.multiplyExact(utf16Delta.toLong(), 4L) + 4L)
      val windowEnd = clampToValidBoundary(snapshot, (base + maxBytes).coerceAtMost(snapshot.byteLength))
      val chunk = snapshot.read(TextRange(TextOffset(base), windowEnd), maxBytes.toInt().coerceAtLeast(1))
      var index = 0
      var remaining = utf16Delta
      while (index < chunk.text.length && remaining > 0) {
        val cp = Character.codePointAt(chunk.text, index)
        val width = Character.charCount(cp)
        if (width > remaining) break
        index += width
        remaining -= width
      }
      TextOffset(chunk.range.start.byteOffset + utf8ByteLength(chunk.text.substring(0, index)))
    }
  }

  private fun isWordCodePoint(codePoint: Int): Boolean {
    val type = Character.getType(codePoint)
    return Character.isLetterOrDigit(codePoint) ||
      type == Character.CONNECTOR_PUNCTUATION.toInt() ||
      type == Character.NON_SPACING_MARK.toInt()
  }

  private fun byteOffsetToUtf16Index(text: String, targetBytes: Long): Int? {
    if (targetBytes < 0L) return null
    var bytes = 0L
    var index = 0
    while (index < text.length && bytes < targetBytes) {
      val cp = Character.codePointAt(text, index)
      val width = utf8Width(cp).toLong()
      if (bytes + width > targetBytes) return null
      bytes += width
      index += Character.charCount(cp)
    }
    return index.takeIf { bytes == targetBytes }
  }

  private fun utf8Width(codePoint: Int): Int = when {
    codePoint <= 0x7F -> 1
    codePoint <= 0x7FF -> 2
    codePoint <= 0xFFFF -> 3
    else -> 4
  }
}