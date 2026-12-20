package com.zerostudio.idea.editor.language.lexing

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashSet

/** Stable token identity scoped by a language frontend. */
@JvmInline
value class LexicalTokenKind(val value: String) {
  init {
    require(value.isNotBlank()) { "Token kind must not be blank" }
  }
}

/** Token stream channel, independent of syntax-highlighting presentation. */
enum class LexicalChannel {
  DEFAULT,
  TRIVIA,
  COMMENT,
  ERROR,
}

/**
 * Immutable lexical token with canonical UTF-8 byte coordinates.
 *
 * [stateBefore] and [stateAfter] are opaque frontend checkpoints. They are valid only for the
 * same provider revision and compatible input window; they are not portable across providers.
 */
class LexicalToken(
  val kind: LexicalTokenKind,
  val range: TextRange,
  val channel: LexicalChannel = LexicalChannel.DEFAULT,
  val stateBefore: Long,
  val stateAfter: Long,
  modifiers: Set<String> = emptySet(),
) {
  val modifiers: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(modifiers))

  init {
    require(!range.isEmpty) { "Lexical tokens must cover at least one byte" }
    require(this.modifiers.none { it.isBlank() })
  }

  override fun equals(other: Any?): Boolean =
    other is LexicalToken &&
      kind == other.kind &&
      range == other.range &&
      channel == other.channel &&
      stateBefore == other.stateBefore &&
      stateAfter == other.stateAfter &&
      modifiers == other.modifiers

  override fun hashCode(): Int {
    var result = kind.hashCode()
    result = 31 * result + range.hashCode()
    result = 31 * result + channel.hashCode()
    result = 31 * result + stateBefore.hashCode()
    result = 31 * result + stateAfter.hashCode()
    result = 31 * result + modifiers.hashCode()
    return result
  }
}

/** Completeness of a bounded lexical scan. */
enum class LexingCompleteness {
  COMPLETE,
  PARTIAL,
  TRUNCATED,
}

/**
 * Input for one bounded lexical scan.
 *
 * [startOffset] and [endOffset] are global UTF-8 byte offsets in the borrowed snapshot. The
 * frontend must not decode or retain the complete document merely to scan this interval.
 */
data class LexingRequest(
  val snapshot: DocumentSnapshot,
  val language: LanguageDescriptor,
  val startOffset: Long = 0L,
  val endOffset: Long = snapshot.byteLength,
  val initialState: Long = 0L,
  val maxTokens: Int = DEFAULT_MAX_TOKENS,
  val maxReadBytes: Long = DEFAULT_MAX_READ_BYTES,
) {
  init {
    require(startOffset >= 0L)
    require(endOffset >= startOffset)
    require(endOffset <= snapshot.byteLength)
    require(maxTokens > 0)
    require(maxReadBytes > 0L)
    require(endOffset - startOffset <= maxReadBytes) {
      "Lexing request exceeds its maximum read-byte budget"
    }
  }

  companion object {
    const val DEFAULT_MAX_TOKENS = 250_000
    const val DEFAULT_MAX_READ_BYTES = 4L * 1024L * 1024L
  }
}

/**
 * Immutable bounded token batch.
 *
 * Tokens are ordered and non-overlapping. Gaps are allowed because a frontend may intentionally
 * omit trivia, but callers must not interpret a gap as proof that source bytes are whitespace.
 */
class LexingResult(
  val documentId: com.zerostudio.idea.editor.api.model.DocumentId,
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  val providerId: String,
  val providerRevision: String,
  tokens: List<LexicalToken>,
  val completeness: LexingCompleteness,
  val nextOffset: Long?,
  val finalState: Long,
) {
  val tokens: List<LexicalToken> =
    Collections.unmodifiableList(tokens.toList())

  init {
    require(providerId.isNotBlank())
    require(providerRevision.isNotBlank())
    var previousEnd = -1L
    this.tokens.forEach { token ->
      require(token.range.start.byteOffset >= previousEnd) {
        "Lexical tokens must be ordered and non-overlapping"
      }
      previousEnd = token.range.end.byteOffset
    }
    require(nextOffset == null || nextOffset >= 0L)
    require(completeness != LexingCompleteness.TRUNCATED || nextOffset != null) {
      "A truncated lexical result must provide a continuation offset"
    }
  }
}

/**
 * Restartable lexer adapter.
 *
 * Implementations must preserve lexical state across bounded windows and edits. A checkpoint may
 * be reused only when provider revision and the unchanged prefix are compatible. Providers must
 * honor cancellation and must not return tokens outside the requested global byte range.
 */
interface IncrementalLexerProvider : AutoCloseable {
  val id: String
  val revision: String
  val priority: Int get() = 0
  val supportedLanguages: Set<com.zerostudio.idea.editor.api.language.LanguageId>

  fun supports(language: LanguageDescriptor): Boolean =
    language.id in supportedLanguages

  suspend fun lex(request: LexingRequest): LexingResult

  override fun close()
}

/** Validates one lexical batch against its exact source snapshot and request. */
fun LexingResult.validateAgainst(
  request: LexingRequest,
  expectedProviderId: String,
  expectedProviderRevision: String,
) {
  if (documentId != request.snapshot.documentId ||
    documentVersion != request.snapshot.version
  ) {
    throw IllegalArgumentException("Lexical result belongs to a different document version")
  }
  require(providerId == expectedProviderId) { "Lexical result provider ID mismatch" }
  require(providerRevision == expectedProviderRevision) {
    "Lexical result provider revision mismatch"
  }
  require(tokens.size <= request.maxTokens) {
    "Lexical result exceeds the token budget of ${request.maxTokens}"
  }
  tokens.forEach { token ->
    require(token.range.start.byteOffset >= request.startOffset)
    require(token.range.end.byteOffset <= request.endOffset)
  }
  nextOffset?.let { offset ->
    require(offset in request.startOffset..request.endOffset)
    require(offset > request.startOffset || request.startOffset == request.endOffset) {
      "Lexical continuation must advance beyond the requested start"
    }
  }
}
