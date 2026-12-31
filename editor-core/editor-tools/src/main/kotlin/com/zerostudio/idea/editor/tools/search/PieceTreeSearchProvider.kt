package com.zerostudio.idea.editor.tools.search

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.features.SearchMatch
import com.zerostudio.idea.editor.api.features.SearchOptions
import com.zerostudio.idea.editor.api.features.SearchProvider
import com.zerostudio.idea.editor.api.features.SearchQuery
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Bounded, streaming, cross-page [SearchProvider] over any authoritative [EditorDocument].
 *
 * Reads the document snapshot in overlapping UTF-8-aligned windows (never flattening the entire
 * document into a String), returns version-bound canonical UTF-8 byte ranges, supports literal
 * and regex queries, whole-word matching, wrap-around, cancellation and atomic replace/replaceAll.
 */
class PieceTreeSearchProvider(
  private val document: EditorDocument,
  private val windowBytes: Int = DEFAULT_WINDOW_BYTES,
  private val overlapBytes: Int = DEFAULT_OVERLAP_BYTES,
  private val maxReplaceAllMatches: Int = DEFAULT_MAX_REPLACE_ALL_MATCHES,
) : SearchProvider {
  init {
    require(windowBytes >= 64) { "Search windowBytes must be at least 64 bytes" }
    require(overlapBytes in 0 until windowBytes) { "Search overlapBytes must be in 0 until windowBytes" }
    require(maxReplaceAllMatches > 0) { "maxReplaceAllMatches must be positive" }
  }

  override suspend fun findNext(query: SearchQuery, from: TextOffset): SearchMatch? {
    val pattern = compilePattern(query) ?: return null
    val snapshot = document.snapshot()
    try {
      val clampedFrom = from.byteOffset.coerceIn(0L, snapshot.byteLength)
      val first = scanRange(
        snapshot = snapshot,
        query = query,
        pattern = pattern,
        rangeStart = clampedFrom,
        rangeEnd = snapshot.byteLength,
        limit = 1,
      ).firstOrNull()
      if (first != null || !query.options.wrapAround || clampedFrom == 0L) return first

      return scanRange(
        snapshot = snapshot,
        query = query,
        pattern = pattern,
        rangeStart = 0L,
        rangeEnd = clampedFrom,
        limit = 1,
      ).firstOrNull()
    } finally {
      snapshot.close()
    }
  }

  override suspend fun findAll(query: SearchQuery, limit: Int?): List<SearchMatch> {
    require(limit == null || limit > 0) { "Search limit must be positive when specified" }
    val pattern = compilePattern(query) ?: return emptyList()
    val effectiveLimit = limit ?: DEFAULT_MAX_RESULTS
    val snapshot = document.snapshot()
    try {
      return scanRange(
        snapshot = snapshot,
        query = query,
        pattern = pattern,
        rangeStart = 0L,
        rangeEnd = snapshot.byteLength,
        limit = effectiveLimit,
      )
    } finally {
      snapshot.close()
    }
  }

  override suspend fun replace(match: SearchMatch, replacement: String): Boolean {
    if (match.documentId != document.id) return false
    val result = document.apply(
      EditTransaction(
        expectedVersion = match.documentVersion,
        edits = listOf(TextEdit(match.range, replacement)),
        label = "Replace match",
        origin = EditOrigin.USER,
      ),
    )
    return result is EditApplyResult.Applied
  }

  override suspend fun replaceAll(query: SearchQuery, replacement: String): Long {
    val pattern = compilePattern(query) ?: return 0L
    val snapshot = document.snapshot()
    val matches = try {
      scanRange(
        snapshot = snapshot,
        query = query,
        pattern = pattern,
        rangeStart = 0L,
        rangeEnd = snapshot.byteLength,
        limit = maxReplaceAllMatches,
      )
    } finally {
      snapshot.close()
    }
    if (matches.isEmpty()) return 0L

    val edits = matches.map { match ->
      val text = if (query.options.regularExpression) {
        expandRegexReplacement(pattern, match.matchedText.orEmpty(), replacement)
      } else {
        replacement
      }
      TextEdit(match.range, text)
    }
    val applied = document.apply(
      EditTransaction(
        expectedVersion = matches.first().documentVersion,
        edits = edits,
        label = "Replace all",
        origin = EditOrigin.USER,
      ),
    )
    return if (applied is EditApplyResult.Applied) matches.size.toLong() else 0L
  }

  private suspend fun scanRange(
    snapshot: DocumentSnapshot,
    query: SearchQuery,
    pattern: Pattern,
    rangeStart: Long,
    rangeEnd: Long,
    limit: Int,
  ): List<SearchMatch> {
    if (rangeStart >= rangeEnd || snapshot.byteLength == 0L || limit <= 0) return emptyList()
    val results = ArrayList<SearchMatch>(minOf(limit, 64))
    val context = currentCoroutineContext()
    var emitFromOffset = rangeStart
    var windowStart = rangeStart
    val effectiveEnd = minOf(rangeEnd, snapshot.byteLength)

    while (windowStart < effectiveEnd && results.size < limit) {
      context.ensureActive()
      val windowReadEnd = minOf(
        snapshot.byteLength,
        windowStart + windowBytes.toLong(),
      )
      val requested = TextRange(TextOffset(windowStart), TextOffset(windowReadEnd))
      val chunk = snapshot.readBounded(requested, windowBytes)
      val chunkStart = chunk.range.start.byteOffset
      val chunkEnd = chunk.range.end.byteOffset
      if (chunkEnd <= chunkStart) break

      val text = chunk.text
      val matcher = pattern.matcher(text)
      var searchIndex = 0

      while (searchIndex <= text.length && results.size < limit) {
        context.ensureActive()
        if (!matcher.find(searchIndex)) break

        val matchStartChar = matcher.start()
        val matchEndChar = matcher.end()
        val matchStartByte = chunkStart + utf8ByteLength(text, 0, matchStartChar)
        val matchEndByte = matchStartByte + utf8ByteLength(text, matchStartChar, matchEndChar)

        if (matchStartByte >= effectiveEnd) return results
        if (matchEndByte <= effectiveEnd &&
          matchStartByte >= emitFromOffset &&
          (!query.options.wholeWord || isWholeWord(text, matchStartChar, matchEndChar))
        ) {
          val captures = if (matcher.groupCount() > 0 && query.options.regularExpression) {
            (1..matcher.groupCount()).mapNotNull { group ->
              val gStart = matcher.start(group)
              val gEnd = matcher.end(group)
              if (gStart < 0 || gEnd < gStart) {
                null
              } else {
                val gStartByte = chunkStart + utf8ByteLength(text, 0, gStart)
                val gEndByte = gStartByte + utf8ByteLength(text, gStart, gEnd)
                TextRange(TextOffset(gStartByte), TextOffset(gEndByte))
              }
            }
          } else {
            emptyList()
          }
          results += SearchMatch(
            documentId = snapshot.documentId,
            documentVersion = snapshot.version,
            range = TextRange(TextOffset(matchStartByte), TextOffset(matchEndByte)),
            matchedText = text.substring(matchStartChar, matchEndChar),
            captures = captures,
          )
          emitFromOffset = if (matchEndByte > matchStartByte) matchEndByte else matchStartByte + 1L
        }

        searchIndex = if (matchEndChar > matchStartChar) {
          matchEndChar
        } else if (matchStartChar < text.length) {
          matchStartChar + Character.charCount(Character.codePointAt(text, matchStartChar))
        } else {
          break
        }
      }

      if (chunkEnd >= effectiveEnd || chunkEnd >= snapshot.byteLength) break
      val nextCandidate = (chunkEnd - overlapBytes.toLong()).coerceAtLeast(chunkStart + 1L)
      val alignedNext = alignForwardToBoundary(snapshot, nextCandidate, chunkEnd)
      windowStart = if (alignedNext > windowStart) alignedNext else chunkEnd
      if (emitFromOffset < windowStart) emitFromOffset = windowStart
    }

    return results
  }

  private suspend fun alignForwardToBoundary(
    snapshot: DocumentSnapshot,
    candidate: Long,
    upperBound: Long,
  ): Long {
    var cursor = candidate.coerceIn(0L, upperBound)
    while (cursor < upperBound) {
      val valid = try {
        snapshot.coordinateAt(TextOffset(cursor), TextCoordinateEncoding.UTF8)
        true
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: IllegalArgumentException) {
        false
      }
      if (valid) return cursor
      cursor++
    }
    return upperBound
  }

  private fun compilePattern(query: SearchQuery): Pattern? {
    if (query.pattern.isEmpty()) return null
    val options = query.options
    var flags = 0
    if (!options.caseSensitive) {
      flags = flags or Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE
    }
    if (options.regularExpression) {
      flags = flags or Pattern.MULTILINE
      return Pattern.compile(query.pattern, flags)
    }
    return Pattern.compile(Pattern.quote(query.pattern), flags)
  }

  private fun expandRegexReplacement(
    pattern: Pattern,
    matchedText: String,
    replacement: String,
  ): String {
    val matcher = pattern.matcher(matchedText)
    if (!matcher.matches()) return replacement
    val buffer = StringBuffer()
    matcher.appendReplacement(buffer, replacement)
    matcher.appendTail(buffer)
    return buffer.toString()
  }

  private fun isWholeWord(text: String, startChar: Int, endChar: Int): Boolean {
    val leftIsWord = startChar > 0 && isWordCodePoint(Character.codePointBefore(text, startChar))
    val rightIsWord = endChar < text.length && isWordCodePoint(Character.codePointAt(text, endChar))
    return !leftIsWord && !rightIsWord
  }

  private fun isWordCodePoint(codePoint: Int): Boolean {
    val type = Character.getType(codePoint)
    return Character.isLetterOrDigit(codePoint) ||
      type == Character.CONNECTOR_PUNCTUATION.toInt()
  }

  private fun utf8ByteLength(text: String, start: Int, end: Int): Long {
    var bytes = 0L
    var index = start
    while (index < end) {
      val cp = Character.codePointAt(text, index)
      bytes = Math.addExact(
        bytes,
        when {
          cp <= 0x7F -> 1L
          cp <= 0x7FF -> 2L
          cp <= 0xFFFF -> 3L
          else -> 4L
        },
      )
      index += Character.charCount(cp)
    }
    return bytes
  }

  companion object {
    const val DEFAULT_WINDOW_BYTES = 256 * 1024
    const val DEFAULT_OVERLAP_BYTES = 4 * 1024
    const val DEFAULT_MAX_RESULTS = 10_000
    const val DEFAULT_MAX_REPLACE_ALL_MATCHES = 50_000
  }
}