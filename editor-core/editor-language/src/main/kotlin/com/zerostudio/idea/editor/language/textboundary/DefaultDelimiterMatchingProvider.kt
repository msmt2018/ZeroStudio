package com.zerostudio.idea.editor.language.textboundary

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.textboundary.DelimiterDirection
import com.zerostudio.idea.editor.api.textboundary.DelimiterMatch
import com.zerostudio.idea.editor.api.textboundary.DelimiterMatchPrecision
import com.zerostudio.idea.editor.api.textboundary.DelimiterMatchRequest
import com.zerostudio.idea.editor.api.textboundary.DelimiterMatchingProvider
import com.zerostudio.idea.editor.api.textboundary.requireMatches
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Bounded textual delimiter matcher (`()`, `[]`, `{}`, etc.).
 * Respects [DelimiterMatchRequest.requireLexicalContext]: returns `null` instead of claiming a
 * fallback match when the caller demands lexical or AST evidence.
 */
class DefaultDelimiterMatchingProvider(
  override val id: String = "zerostudio.text.delimiter",
  override val priority: Int = 1,
) : DelimiterMatchingProvider {
  override suspend fun match(
    snapshot: DocumentSnapshot,
    request: DelimiterMatchRequest,
  ): DelimiterMatch? {
    snapshot.requireMatches(request.documentId, request.documentVersion)
    if (request.requireLexicalContext) return null

    val searchStart = request.searchRange.start.byteOffset
    val searchEnd = minOf(request.searchRange.end.byteOffset, snapshot.byteLength)
    if (searchEnd <= searchStart) return null
    val readEnd = minOf(searchEnd, searchStart + request.maxScanBytes.toLong())
    val chunk = snapshot.readBounded(
      TextRange(TextOffset(searchStart), TextOffset(readEnd)),
      request.maxScanBytes,
    )
    currentCoroutineContext().ensureActive()

    val baseByte = chunk.range.start.byteOffset
    val text = chunk.text
    val caretLocalByte = request.offset.byteOffset - baseByte
    val caretChar = byteOffsetToCharIndex(text, caretLocalByte) ?: return null

    for (pair in request.pairs) {
      if (pair.isSymmetric) continue
      val open = pair.opening
      val close = pair.closing

      if (text.startsWith(open, caretChar)) {
        val closeChar = findForward(text, caretChar + open.length, open, close, request.ignoreEscaped)
        if (closeChar >= 0) {
          val openStart = baseByte + utf8Length(text, 0, caretChar)
          val openEnd = openStart + utf8Length(text, caretChar, caretChar + open.length)
          val closeStart = baseByte + utf8Length(text, 0, closeChar)
          val closeEnd = closeStart + utf8Length(text, closeChar, closeChar + close.length)
          return DelimiterMatch(
            providerId = id,
            documentId = request.documentId,
            documentVersion = request.documentVersion,
            pair = pair,
            openingRange = TextRange(TextOffset(openStart), TextOffset(openEnd)),
            closingRange = TextRange(TextOffset(closeStart), TextOffset(closeEnd)),
            direction = DelimiterDirection.AT_OPENING,
            nestingDepth = 0,
            precision = DelimiterMatchPrecision.FALLBACK,
          ).requireMatches(request)
        }
      }

      if (text.startsWith(close, caretChar)) {
        val openChar = findBackward(text, caretChar - 1, open, close, request.ignoreEscaped)
        if (openChar >= 0) {
          val openStart = baseByte + utf8Length(text, 0, openChar)
          val openEnd = openStart + utf8Length(text, openChar, openChar + open.length)
          val closeStart = baseByte + utf8Length(text, 0, caretChar)
          val closeEnd = closeStart + utf8Length(text, caretChar, caretChar + close.length)
          return DelimiterMatch(
            providerId = id,
            documentId = request.documentId,
            documentVersion = request.documentVersion,
            pair = pair,
            openingRange = TextRange(TextOffset(openStart), TextOffset(openEnd)),
            closingRange = TextRange(TextOffset(closeStart), TextOffset(closeEnd)),
            direction = DelimiterDirection.AT_CLOSING,
            nestingDepth = 0,
            precision = DelimiterMatchPrecision.FALLBACK,
          ).requireMatches(request)
        }
      }
    }
    return null
  }

  private fun findForward(
    text: String,
    from: Int,
    open: String,
    close: String,
    ignoreEscaped: Boolean,
  ): Int {
    var depth = 1
    var index = from
    while (index < text.length) {
      if (ignoreEscaped && isEscaped(text, index)) {
        index++
        continue
      }
      if (text.startsWith(open, index)) {
        depth++
        index += open.length
      } else if (text.startsWith(close, index)) {
        depth--
        if (depth == 0) return index
        index += close.length
      } else {
        index++
      }
    }
    return -1
  }

  private fun findBackward(
    text: String,
    from: Int,
    open: String,
    close: String,
    ignoreEscaped: Boolean,
  ): Int {
    var depth = 1
    var index = from
    while (index >= 0) {
      val openStart = index - open.length + 1
      val closeStart = index - close.length + 1
      if (closeStart >= 0 && text.startsWith(close, closeStart) &&
        !(ignoreEscaped && isEscaped(text, closeStart))
      ) {
        depth++
        index = closeStart - 1
      } else if (openStart >= 0 && text.startsWith(open, openStart) &&
        !(ignoreEscaped && isEscaped(text, openStart))
      ) {
        depth--
        if (depth == 0) return openStart
        index = openStart - 1
      } else {
        index--
      }
    }
    return -1
  }

  private fun isEscaped(text: String, index: Int): Boolean {
    var backslashes = 0
    var cursor = index - 1
    while (cursor >= 0 && text[cursor] == '\\') {
      backslashes++
      cursor--
    }
    return (backslashes and 1) == 1
  }

  private fun byteOffsetToCharIndex(text: String, byteOffset: Long): Int? {
    if (byteOffset < 0L) return null
    var bytes = 0L
    var index = 0
    while (index < text.length && bytes < byteOffset) {
      val cp = Character.codePointAt(text, index)
      bytes += utf8Width(cp)
      index += Character.charCount(cp)
    }
    return index.takeIf { bytes == byteOffset }
  }

  private fun utf8Length(text: String, start: Int, end: Int): Long {
    var total = 0L
    var index = start
    while (index < end) {
      val cp = Character.codePointAt(text, index)
      total += utf8Width(cp)
      index += Character.charCount(cp)
    }
    return total
  }

  private fun utf8Width(cp: Int): Int = when {
    cp <= 0x7F -> 1
    cp <= 0x7FF -> 2
    cp <= 0xFFFF -> 3
    else -> 4
  }
}