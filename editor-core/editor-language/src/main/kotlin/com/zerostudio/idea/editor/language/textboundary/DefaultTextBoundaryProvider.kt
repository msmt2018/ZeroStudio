package com.zerostudio.idea.editor.language.textboundary

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.textboundary.TextBoundaryCapabilities
import com.zerostudio.idea.editor.api.textboundary.TextBoundaryProvider
import com.zerostudio.idea.editor.api.textboundary.TextSegment
import com.zerostudio.idea.editor.api.textboundary.TextSegmentClassification
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationCompleteness
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationKind
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationRequest
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationResult
import com.zerostudio.idea.editor.api.textboundary.requireMatches
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.BreakIterator
import java.util.Locale

/**
 * Bounded Unicode grapheme, word and deterministic code-subword segmentation provider.
 * Splits identifiers across `camelCase`, `PascalCase`, `HTTPServer`, `snake_case`, `kebab-case`
 * and digit transitions using canonical UTF-8 byte ranges.
 */
class DefaultTextBoundaryProvider(
  override val id: String = "zerostudio.unicode.boundary",
  override val priority: Int = 10,
  private val locale: Locale = Locale.ROOT,
  private val maxReadChunkBytes: Int = 64 * 1024,
) : TextBoundaryProvider {
  init {
    require(id.isNotBlank())
    require(maxReadChunkBytes >= 4)
  }

  override val capabilities: TextBoundaryCapabilities = TextBoundaryCapabilities(
    setOf(
      TextSegmentationKind.GRAPHEME,
      TextSegmentationKind.WORD,
      TextSegmentationKind.SUBWORD,
    ),
  )

  override suspend fun segment(
    snapshot: DocumentSnapshot,
    request: TextSegmentationRequest,
  ): TextSegmentationResult {
    snapshot.requireMatches(request.documentId, request.documentVersion)
    require(request.range.end.byteOffset <= snapshot.byteLength) {
      "Segmentation request range exceeds snapshot byte length"
    }
    if (request.range.isEmpty) {
      return TextSegmentationResult(
        providerId = id,
        documentId = request.documentId,
        documentVersion = request.documentVersion,
        requestedRange = request.range,
        segments = emptyList(),
        completeness = TextSegmentationCompleteness.COMPLETE,
      ).requireMatches(request)
    }

    val readBudget = minOf(request.range.length, maxReadChunkBytes.toLong()).toInt()
    val chunk = snapshot.readBounded(request.range, readBudget)
    currentCoroutineContext().ensureActive()

    val baseByte = chunk.range.start.byteOffset
    val chunkEndByte = chunk.range.end.byteOffset
    val text = chunk.text
    val collected = ArrayList<TextSegment>()
    val separators = request.options.wordSeparators.orEmpty()

    if (TextSegmentationKind.GRAPHEME in request.kinds) {
      collectGraphemes(text, baseByte, request, separators, collected)
    }
    if (TextSegmentationKind.WORD in request.kinds || TextSegmentationKind.SUBWORD in request.kinds) {
      collectWordsAndSubwords(text, baseByte, request, separators, collected)
    }

    collected.sortWith(
      compareBy<TextSegment>({ it.range.start.byteOffset }, { it.kind.ordinal }),
    )

    val reachedBudget = collected.size > request.maxSegments
    val finalSegments = if (reachedBudget) {
      collected.subList(0, request.maxSegments).toList()
    } else {
      collected
    }

    val maxEnd = finalSegments.maxOfOrNull { it.range.end.byteOffset } ?: baseByte
    val canContinue = (reachedBudget || !chunk.isComplete) &&
      maxEnd > request.range.start.byteOffset &&
      maxEnd < request.range.end.byteOffset

    val completeness = when {
      reachedBudget && canContinue -> TextSegmentationCompleteness.TRUNCATED
      !chunk.isComplete && chunkEndByte < request.range.end.byteOffset ->
        TextSegmentationCompleteness.PARTIAL
      else -> TextSegmentationCompleteness.COMPLETE
    }
    val continuation = when (completeness) {
      TextSegmentationCompleteness.COMPLETE -> null
      TextSegmentationCompleteness.TRUNCATED -> TextOffset(maxEnd)
      TextSegmentationCompleteness.PARTIAL -> TextOffset(chunkEndByte)
    }

    return TextSegmentationResult(
      providerId = id,
      documentId = request.documentId,
      documentVersion = request.documentVersion,
      requestedRange = request.range,
      segments = finalSegments,
      completeness = completeness,
      continuationOffset = continuation,
    ).requireMatches(request)
  }

  private fun collectGraphemes(
    text: String,
    baseByte: Long,
    request: TextSegmentationRequest,
    separators: String,
    out: MutableList<TextSegment>,
  ) {
    val iterator = BreakIterator.getCharacterInstance(locale)
    iterator.setText(text)
    var startChar = iterator.first()
    var endChar = iterator.next()
    var startByte = baseByte
    while (endChar != BreakIterator.DONE) {
      val endByte = startByte + utf8Length(text, startChar, endChar)
      val classification = classifySlice(text, startChar, endChar, separators)
      if (shouldInclude(classification, request)) {
        out += TextSegment(
          range = TextRange(TextOffset(startByte), TextOffset(endByte)),
          kind = TextSegmentationKind.GRAPHEME,
          classification = classification,
        )
      }
      startChar = endChar
      startByte = endByte
      endChar = iterator.next()
    }
  }

  private fun collectWordsAndSubwords(
    text: String,
    baseByte: Long,
    request: TextSegmentationRequest,
    separators: String,
    out: MutableList<TextSegment>,
  ) {
    val includeWords = TextSegmentationKind.WORD in request.kinds
    val includeSubwords = TextSegmentationKind.SUBWORD in request.kinds
    val iterator = BreakIterator.getWordInstance(locale)
    iterator.setText(text)
    var startChar = iterator.first()
    var endChar = iterator.next()
    var startByte = baseByte
    while (endChar != BreakIterator.DONE) {
      val endByte = startByte + utf8Length(text, startChar, endChar)
      val classification = classifySlice(text, startChar, endChar, separators)
      if (shouldInclude(classification, request)) {
        if (includeWords) {
          out += TextSegment(
            range = TextRange(TextOffset(startByte), TextOffset(endByte)),
            kind = TextSegmentationKind.WORD,
            classification = classification,
          )
        }
        if (includeSubwords && classification == TextSegmentClassification.TEXT) {
          emitSubwords(text, startChar, endChar, startByte, out)
        }
      }
      startChar = endChar
      startByte = endByte
      endChar = iterator.next()
    }
  }

  private fun emitSubwords(
    text: String,
    wordStart: Int,
    wordEnd: Int,
    wordStartByte: Long,
    out: MutableList<TextSegment>,
  ) {
    var tokenStart = wordStart
    var tokenStartByte = wordStartByte
    var cursor = wordStart
    var cursorByte = wordStartByte

    fun flush(endChar: Int, endByte: Long) {
      if (endChar > tokenStart) {
        out += TextSegment(
          range = TextRange(TextOffset(tokenStartByte), TextOffset(endByte)),
          kind = TextSegmentationKind.SUBWORD,
          classification = TextSegmentClassification.TEXT,
        )
      }
      tokenStart = endChar
      tokenStartByte = endByte
    }

    while (cursor < wordEnd) {
      val cp = Character.codePointAt(text, cursor)
      val charLen = Character.charCount(cp)
      val byteLen = utf8Width(cp).toLong()

      if (cp == '_'.code || cp == '-'.code) {
        flush(cursor, cursorByte)
        cursor += charLen
        cursorByte += byteLen
        tokenStart = cursor
        tokenStartByte = cursorByte
        continue
      }

      if (cursor > tokenStart) {
        val prevCp = Character.codePointBefore(text, cursor)
        val nextCursor = cursor + charLen
        val nextCp = if (nextCursor < wordEnd) Character.codePointAt(text, nextCursor) else -1
        val lowerToUpper = Character.isLowerCase(prevCp) && Character.isUpperCase(cp)
        val acronymBoundary = Character.isUpperCase(prevCp) && Character.isUpperCase(cp) &&
          nextCp >= 0 && Character.isLowerCase(nextCp)
        val digitTransition = Character.isDigit(prevCp) != Character.isDigit(cp)
        if (lowerToUpper || acronymBoundary || digitTransition) {
          flush(cursor, cursorByte)
        }
      }

      cursor += charLen
      cursorByte += byteLen
    }
    flush(wordEnd, cursorByte)
  }

  private fun classifySlice(
    text: String,
    start: Int,
    end: Int,
    separators: String,
  ): TextSegmentClassification {
    val first = Character.codePointAt(text, start)
    return when {
      Character.isWhitespace(first) -> TextSegmentClassification.WHITESPACE
      Character.isLetterOrDigit(first) || first == '_'.code -> TextSegmentClassification.TEXT
      first <= 0xFFFF && first.toChar() in separators -> TextSegmentClassification.PUNCTUATION
      text.substring(start, end).all { isPunctuation(it) } -> TextSegmentClassification.PUNCTUATION
      else -> TextSegmentClassification.OTHER
    }
  }

  private fun shouldInclude(
    classification: TextSegmentClassification,
    request: TextSegmentationRequest,
  ): Boolean = when (classification) {
    TextSegmentClassification.WHITESPACE -> request.options.includeWhitespace
    TextSegmentClassification.PUNCTUATION -> request.options.includePunctuation
    TextSegmentClassification.TEXT,
    TextSegmentClassification.OTHER,
    -> true
  }

  private fun isPunctuation(ch: Char): Boolean = when (ch.category) {
    CharCategory.CONNECTOR_PUNCTUATION,
    CharCategory.DASH_PUNCTUATION,
    CharCategory.START_PUNCTUATION,
    CharCategory.END_PUNCTUATION,
    CharCategory.INITIAL_QUOTE_PUNCTUATION,
    CharCategory.FINAL_QUOTE_PUNCTUATION,
    CharCategory.OTHER_PUNCTUATION,
    -> true
    else -> false
  }

  private fun utf8Length(text: String, start: Int, end: Int): Long {
    var total = 0L
    var index = start
    while (index < end) {
      val cp = Character.codePointAt(text, index)
      total = Math.addExact(total, utf8Width(cp).toLong())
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