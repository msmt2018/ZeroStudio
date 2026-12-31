package com.zerostudio.idea.editor.document.storage

import x.github.module.piecetable.PieceTreeSnapshot

/**
 * Column unit for the Piece Tree coordinate index.
 *
 * The document-wide offset is always UTF-8 bytes. Column units are explicit and zero-based.
 */
enum class PieceTreeCoordinateEncoding {
  UTF8,
  UTF16,
  UTF32,
}

/** A zero-based line and column in an explicitly selected encoding. */
data class PieceTreeTextCoordinate(
  val line: Long,
  val column: Long,
  val encoding: PieceTreeCoordinateEncoding,
) {
  init {
    require(line >= 0L)
    require(column >= 0L)
  }
}

/**
 * Sparse, version-bound mapping between canonical UTF-8 byte offsets and Piece Tree coordinates.
 *
 * PieceTreeTextBuffer stores UTF-16 code units. This index performs explicit Unicode-scalar
 * boundary conversion and never casts UTF-8 byte offsets to UTF-16 offsets. Checkpoints bound
 * the amount of line metadata retained; line contents are read from the authoritative Piece Tree
 * only while the matching version is held under its read lock.
 *
 * The index is intentionally immutable. Any edit changes the Piece Tree version and makes this
 * index stale; callers must build a new index after a committed edit.
 */
class PieceTreeUtf8CoordinateIndex internal constructor(
  private val owner: PieceTreeDocumentBuffer?,
  val version: Int,
  val lineCount: Int,
  private val eol: String,
  private val checkpoints: List<Checkpoint>,
  val byteLength: Long,
  private val snapshot: x.github.module.piecetable.PieceTreeSnapshot? = null,
) {
  internal data class Checkpoint(
    val line: Int,
    val byteOffset: Long,
    val utf16Offset: Long = 0L,
  )

  init {
    require(version >= 0)
    require(lineCount > 0)
    require(checkpoints.isNotEmpty() && checkpoints.first() == Checkpoint(0, 0L))
    require(byteLength >= 0L)
    require((owner == null) != (snapshot == null)) {
      "A coordinate index must be bound to exactly one live owner or immutable snapshot"
    }
    require(snapshot == null || snapshot.versionId == version)
    require(snapshot == null || snapshot.lineCount == lineCount)
  }

  /**
   * Rebinds the sparse index to the immutable snapshot captured with this exact version.
   *
   * The returned index no longer consults the mutable owner and remains valid after later edits,
   * compaction, EOL changes, or owner close.
   */
  internal fun forSnapshot(snapshot: PieceTreeSnapshot): PieceTreeUtf8CoordinateIndex {
    require(snapshot.versionId == version) { "Snapshot and coordinate index versions differ" }
    require(snapshot.lineCount == lineCount) { "Snapshot and coordinate index line counts differ" }
    return PieceTreeUtf8CoordinateIndex(
      owner = null,
      version = version,
      lineCount = lineCount,
      eol = eol,
      checkpoints = checkpoints,
      byteLength = byteLength,
      snapshot = snapshot,
    )
  }

  /**
   * Maps a zero-based UTF-16 line/column to the absolute Piece Tree offset.
   *
   * The returned offset is used only at the storage boundary. Public editor coordinates remain
   * canonical UTF-8 byte offsets. The sparse checkpoint limits the line scan to at most one
   * checkpoint interval.
   */
  fun utf16OffsetAt(line: Long, columnUtf16: Long): Int = withStableRead {
    require(line in 0 until lineCount.toLong()) { "Line is outside the document" }
    require(columnUtf16 in 0..Int.MAX_VALUE.toLong()) { "UTF-16 column exceeds storage range" }
    val target = line.toInt()
    val checkpoint = checkpointForLine(target)
    var current = checkpoint.line
    var absolute = checkpoint.utf16Offset
    var lineStartUtf16 = checkpoint.utf16Offset
    while (current < target) {
      val content = lineContent(current + 1, lineStartUtf16)
      val advance = Math.addExact(content.length.toLong(), eol.length.toLong())
      absolute = Math.addExact(absolute, advance)
      lineStartUtf16 = Math.addExact(lineStartUtf16, advance)
      current++
    }
    val content = lineContent(target + 1, lineStartUtf16)
    val column = columnUtf16.toInt()
    require(column <= content.length) { "UTF-16 column exceeds line length" }
    if (column > 0 && column < content.length) {
      require(!(content[column - 1].isHighSurrogate() && content[column].isLowSurrogate())) {
        "UTF-16 column splits a Unicode scalar"
      }
    }
    Math.addExact(absolute, column.toLong()).also {
      require(it <= Int.MAX_VALUE.toLong()) { "Piece Tree storage offset exceeds Int range" }
    }.toInt()
  }

  /** Maps a zero-based line/column to a canonical UTF-8 byte offset. */
  fun offsetAt(
    line: Long,
    column: Long,
    encoding: PieceTreeCoordinateEncoding,
  ): Long = withStableRead {
    require(line in 0 until lineCount.toLong()) { "Line is outside the document" }
    require(column >= 0L) { "Column must be non-negative" }
    val targetLine = line.toInt()
    val checkpoint = checkpointForLine(targetLine)
    var currentLine = checkpoint.line
    var lineStartByte = checkpoint.byteOffset
    var lineStartUtf16 = checkpoint.utf16Offset

    while (currentLine < targetLine) {
      val text = lineContent(currentLine + 1, lineStartUtf16)
      lineStartByte = Math.addExact(lineStartByte, utf8Length(text))
      lineStartByte = Math.addExact(lineStartByte, eolByteLength)
      lineStartUtf16 = Math.addExact(lineStartUtf16, text.length.toLong() + eol.length)
      currentLine++
    }

    val text = lineContent(targetLine + 1, lineStartUtf16)
    Math.addExact(lineStartByte, columnToUtf8Byte(text, column, encoding))
  }

  /**
   * Maps a canonical UTF-8 byte offset to a zero-based line/column.
   *
   * Offsets inside a multibyte scalar or inside a multi-byte line terminator (for example between
   * CR and LF) are rejected instead of being rounded to a nearby character boundary.
   */
  fun coordinateAt(
    byteOffset: Long,
    encoding: PieceTreeCoordinateEncoding,
  ): PieceTreeTextCoordinate = withStableRead {
    require(byteOffset in 0..byteLength) { "Byte offset is outside the document" }
    val checkpoint = checkpointForByteOffset(byteOffset)
    var currentLine = checkpoint.line
    var lineStartByte = checkpoint.byteOffset
    var lineStartUtf16 = checkpoint.utf16Offset

    while (currentLine < lineCount) {
      val text = lineContent(currentLine + 1, lineStartUtf16)
      val lineEndByte = Math.addExact(lineStartByte, utf8Length(text))
      if (byteOffset <= lineEndByte) {
        val byteColumn = byteOffset - lineStartByte
        return@withStableRead PieceTreeTextCoordinate(
          line = currentLine.toLong(),
          column = utf8ByteToColumn(text, byteColumn, encoding),
          encoding = encoding,
        )
      }

      if (currentLine == lineCount - 1) break
      val nextLineStart = Math.addExact(lineEndByte, eolByteLength)
      require(byteOffset >= nextLineStart) {
        "Byte offset splits a line terminator"
      }
      lineStartByte = nextLineStart
      lineStartUtf16 = Math.addExact(lineStartUtf16, text.length.toLong() + eol.length)
      currentLine++
      if (byteOffset == lineStartByte) {
        return@withStableRead PieceTreeTextCoordinate(
          line = currentLine.toLong(),
          column = 0L,
          encoding = encoding,
        )
      }
    }

    error("Unable to resolve byte offset in the indexed document")
  }

  private fun checkpointForLine(line: Int): Checkpoint {
    var low = 0
    var high = checkpoints.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      if (checkpoints[middle].line <= line) low = middle + 1 else high = middle - 1
    }
    return checkpoints[high.coerceAtLeast(0)]
  }

  private fun checkpointForByteOffset(offset: Long): Checkpoint {
    var low = 0
    var high = checkpoints.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      if (checkpoints[middle].byteOffset <= offset) low = middle + 1 else high = middle - 1
    }
    return checkpoints[high.coerceAtLeast(0)]
  }

  private val eolByteLength: Long = utf8Length(eol)

  /**
   * Reads one line from the immutable snapshot in bounded piece chunks rather than calling
   * `snapshot[offset]` per character (which would do an O(log pieces) binary search per char).
   */
  private fun lineContent(lineNumber: Int, lineStartUtf16Offset: Long): String {
    val stableSnapshot = snapshot
    if (stableSnapshot == null) {
      return checkNotNull(owner) { "Live coordinate index has no owner" }.lineContent(lineNumber)
    }

    require(lineStartUtf16Offset in 0..stableSnapshot.length.toLong()) {
      "Snapshot line start is outside the captured document"
    }
    val start = Math.toIntExact(lineStartUtf16Offset)
    val totalLength = stableSnapshot.length
    if (start >= totalLength) return ""

    val firstEolChar = eol[0]
    val result = StringBuilder()
    var cursor = start
    while (cursor < totalLength) {
      val chunk = stableSnapshot.getNearestChunk(cursor, LINE_SCAN_CHUNK_CHARS)
      if (chunk.isEmpty()) break
      var foundIndex = -1
      var localIndex = 0
      while (localIndex < chunk.length) {
        if (chunk[localIndex] == firstEolChar) {
          val matches = when {
            eol.length == 1 -> true
            localIndex + 1 < chunk.length -> chunk[localIndex + 1] == eol[1] && eol.length == 2
            else -> matchesEolAt(stableSnapshot, cursor + localIndex)
          }
          if (matches) {
            foundIndex = localIndex
            break
          }
        }
        localIndex++
      }
      if (foundIndex >= 0) {
        result.append(chunk, 0, foundIndex)
        return result.toString()
      }
      result.append(chunk)
      cursor += chunk.length
    }
    return result.toString()
  }

  private fun matchesEolAt(snapshot: PieceTreeSnapshot, offset: Int): Boolean {
    if (offset + eol.length > snapshot.length) return false
    for (index in eol.indices) {
      if (snapshot[offset + index] != eol[index]) return false
    }
    return true
  }

  private fun <T> withStableRead(action: () -> T): T {
    val stableSnapshot = snapshot
    if (stableSnapshot != null) {
      check(stableSnapshot.versionId == version) {
        "Snapshot coordinate index version changed unexpectedly"
      }
      return action()
    }
    return checkNotNull(owner) { "Live coordinate index has no owner" }
      .withVersionedRead(version, action)
  }

  private fun columnToUtf8Byte(
    text: String,
    requestedColumn: Long,
    encoding: PieceTreeCoordinateEncoding,
  ): Long {
    var column = 0L
    var bytes = 0L
    var index = 0
    while (index < text.length) {
      if (column == requestedColumn) return bytes
      val codePoint = codePointAt(text, index)
      val utf16Width = if (codePoint > 0xFFFF) 2L else 1L
      val columnWidth = when (encoding) {
        PieceTreeCoordinateEncoding.UTF8 -> utf8Width(codePoint).toLong()
        PieceTreeCoordinateEncoding.UTF16 -> utf16Width
        PieceTreeCoordinateEncoding.UTF32 -> 1L
      }
      if (requestedColumn < column + columnWidth) {
        throw IllegalArgumentException("Column splits a Unicode scalar")
      }
      column = Math.addExact(column, columnWidth)
      bytes = Math.addExact(bytes, utf8Width(codePoint).toLong())
      index += utf16Width.toInt()
    }
    require(column == requestedColumn) { "Column exceeds line length" }
    return bytes
  }

  private fun utf8ByteToColumn(
    text: String,
    requestedBytes: Long,
    encoding: PieceTreeCoordinateEncoding,
  ): Long {
    var bytes = 0L
    var column = 0L
    var index = 0
    while (index < text.length) {
      if (bytes == requestedBytes) return column
      val codePoint = codePointAt(text, index)
      val byteWidth = utf8Width(codePoint).toLong()
      require(requestedBytes >= bytes + byteWidth) {
        "Byte offset splits a UTF-8 encoded Unicode scalar"
      }
      bytes = Math.addExact(bytes, byteWidth)
      column = Math.addExact(
        column,
        when (encoding) {
          PieceTreeCoordinateEncoding.UTF8 -> byteWidth
          PieceTreeCoordinateEncoding.UTF16 -> if (codePoint > 0xFFFF) 2L else 1L
          PieceTreeCoordinateEncoding.UTF32 -> 1L
        },
      )
      index += if (codePoint > 0xFFFF) 2 else 1
    }
    require(bytes == requestedBytes) { "Byte column exceeds line length" }
    return column
  }

  companion object {
    const val CHECKPOINT_LINE_STRIDE = 256
    private const val LINE_SCAN_CHUNK_CHARS = 16 * 1024

    internal fun utf8Length(text: String): Long {
      var bytes = 0L
      var index = 0
      while (index < text.length) {
        val codePoint = codePointAt(text, index)
        bytes = Math.addExact(bytes, utf8Width(codePoint).toLong())
        index += if (codePoint > 0xFFFF) 2 else 1
      }
      return bytes
    }

    private fun codePointAt(text: String, index: Int): Int {
      val first = text[index]
      return when {
        first.isHighSurrogate() -> {
          require(index + 1 < text.length && text[index + 1].isLowSurrogate()) {
            "Document contains an unpaired UTF-16 high surrogate"
          }
          Character.toCodePoint(first, text[index + 1])
        }
        first.isLowSurrogate() -> throw IllegalArgumentException(
          "Document contains an unpaired UTF-16 low surrogate",
        )
        else -> first.code
      }
    }

    private fun utf8Width(codePoint: Int): Int = when {
      codePoint <= 0x7F -> 1
      codePoint <= 0x7FF -> 2
      codePoint <= 0xFFFF -> 3
      else -> 4
    }
  }
}