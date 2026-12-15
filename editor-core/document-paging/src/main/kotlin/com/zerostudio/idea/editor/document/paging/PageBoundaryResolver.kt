package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Aligns a bounded byte window to UTF-8 scalar and CRLF boundaries.
 *
 * The input is a contiguous byte window with a canonical document byte base. Alignment only
 * changes endpoints within that supplied window; callers must provide overlap bytes when a
 * boundary sequence may straddle the window edge.
 */
class PageBoundaryResolver {
  fun resolve(
    bytes: ByteArray,
    documentBaseOffset: Long,
    requestedRange: TextRange,
  ): TextRange? {
    require(documentBaseOffset >= 0L)
    require(requestedRange.start.byteOffset >= documentBaseOffset)
    val windowEnd = Math.addExact(documentBaseOffset, bytes.size.toLong())
    require(requestedRange.end.byteOffset <= windowEnd)
    if (requestedRange.isEmpty) return null

    var start = (requestedRange.start.byteOffset - documentBaseOffset).toInt()
    var end = (requestedRange.end.byteOffset - documentBaseOffset).toInt()
    while (start < end && isContinuation(bytes[start])) start++
    while (end > start && end < bytes.size && isContinuation(bytes[end])) end--

    if (start > 0 && start < bytes.size && bytes[start - 1] == CR && bytes[start] == LF) start++
    if (end > 0 && end < bytes.size && bytes[end - 1] == CR && bytes[end] == LF) end--

    if (start >= end) return null
    return TextRange(
      TextOffset(Math.addExact(documentBaseOffset, start.toLong())),
      TextOffset(Math.addExact(documentBaseOffset, end.toLong())),
    )
  }

  private fun isContinuation(byte: Byte): Boolean = (byte.toInt() and 0xC0) == 0x80

  private companion object {
    const val CR: Byte = 0x0D
    const val LF: Byte = 0x0A
  }
}
