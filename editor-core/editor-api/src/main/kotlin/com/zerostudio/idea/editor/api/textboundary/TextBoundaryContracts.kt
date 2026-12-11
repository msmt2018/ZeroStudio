package com.zerostudio.idea.editor.api.textboundary

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Rejects requests issued for a different document identity or revision before a provider reads
 * or analyzes the snapshot. Providers must call this at the start of each operation.
 */
fun DocumentSnapshot.requireMatches(documentId: DocumentId, version: DocumentVersion) {
  require(this.documentId == documentId) { "Snapshot belongs to a different document" }
  require(this.version == version) { "Snapshot version does not match the request" }
}

/**
 * Segmentation granularity exposed by editor-independent text-boundary providers.
 *
 * Coordinates are always canonical UTF-8 byte offsets. Providers must calculate boundaries from
 * the supplied immutable snapshot and must never split a Unicode scalar or CRLF terminator.
 */
enum class TextSegmentationKind {
  GRAPHEME,
  WORD,
  SUBWORD,
}

enum class TextSegmentClassification {
  TEXT,
  WHITESPACE,
  PUNCTUATION,
  OTHER,
}

data class TextBoundaryOptions(
  val includeWhitespace: Boolean = false,
  val includePunctuation: Boolean = false,
  /** Additional characters treated as word separators by code-editor word segmentation. */
  val wordSeparators: String? = null,
  /** Maximum number of decoded UTF-8 bytes a provider may inspect beyond the requested range. */
  val contextBytes: Int = 4 * 1024,
) {
  init {
    require(contextBytes in 0..TextSegmentationRequest.MAX_CONTEXT_BYTES)
    require(wordSeparators == null || (wordSeparators.length <= 4_096 && wordSeparators.isWellFormedUtf16())) {
      "Word separators must not contain unpaired UTF-16 surrogates"
    }
  }
}

private fun String.isWellFormedUtf16(): Boolean {
  var index = 0
  while (index < length) {
    val current = this[index]
    when {
      Character.isHighSurrogate(current) -> {
        if (index + 1 >= length || !Character.isLowSurrogate(this[index + 1])) return false
        index += 2
      }
      Character.isLowSurrogate(current) -> return false
      else -> index++
    }
  }
  return true
}

/** A non-empty, version-bound text segment. */
data class TextSegment(
  val range: TextRange,
  val kind: TextSegmentationKind,
  val classification: TextSegmentClassification = TextSegmentClassification.TEXT,
) {
  init {
    require(!range.isEmpty) { "Text segments must not be empty" }
  }
}

enum class TextSegmentationCompleteness {
  /** Every eligible segment in the requested range was returned. */
  COMPLETE,
  /** A provider-specific bounded analysis limit stopped the result before the requested end. */
  PARTIAL,
  /** The result reached the caller's explicit result budget. */
  TRUNCATED,
}

/**
 * Immutable result from one provider and one exact document revision.
 *
 * Segments are sorted by ascending global offset and granularity. Different granularities may
 * overlap (for example a WORD containing several SUBWORD segments), but segments of the same kind
 * must not overlap. Gaps are permitted when the request excludes whitespace/punctuation. For
 * COMPLETE results, the provider has examined the complete requested range even when classes were filtered out.
 */
class TextSegmentationResult(
  val providerId: String,
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val requestedRange: TextRange,
  segments: List<TextSegment>,
  val completeness: TextSegmentationCompleteness,
  val continuationOffset: TextOffset? = null,
) {
  val segments: List<TextSegment> = Collections.unmodifiableList(ArrayList(segments))

  init {
    require(providerId.isNotBlank())
    require(this.segments.zipWithNext().all { (left, right) ->
      left.range.start.byteOffset < right.range.start.byteOffset ||
        (left.range.start.byteOffset == right.range.start.byteOffset &&
          left.kind.ordinal <= right.kind.ordinal)
    }) { "Segments must be sorted by start offset and segmentation kind" }
    require(this.segments.groupBy(TextSegment::kind).values.all { sameKindSegments ->
      sameKindSegments.zipWithNext().all { (left, right) ->
        left.range.end.byteOffset <= right.range.start.byteOffset
      }
    }) { "Segments of the same granularity must not overlap" }
    require(this.segments.all { segment ->
      segment.range.start.byteOffset >= requestedRange.start.byteOffset &&
        segment.range.end.byteOffset <= requestedRange.end.byteOffset
    }) { "Segments must be contained in the requested range" }

    when (completeness) {
      TextSegmentationCompleteness.COMPLETE -> require(continuationOffset == null) {
        "Complete results cannot have a continuation offset"
      }
      TextSegmentationCompleteness.PARTIAL,
      TextSegmentationCompleteness.TRUNCATED,
      -> {
        requireNotNull(continuationOffset) {
          "Incomplete results must identify the next global offset to inspect"
        }
        require(continuationOffset.byteOffset > requestedRange.start.byteOffset)
        require(continuationOffset.byteOffset < requestedRange.end.byteOffset)
        require(this.segments.all { it.range.end.byteOffset <= continuationOffset.byteOffset }) {
          "Segments must not extend beyond the continuation offset"
        }
      }
    }
  }
}

/** Explicit capability declaration; an absent kind is unsupported, not an empty result. */
class TextBoundaryCapabilities(kinds: Set<TextSegmentationKind>) {
  val kinds: Set<TextSegmentationKind> =
    Collections.unmodifiableSet(if (kinds.isEmpty()) emptySet() else HashSet(kinds))

  fun supports(kind: TextSegmentationKind): Boolean = kind in kinds
}

/**
 * Request for bounded Unicode/code-aware segmentation.
 *
 * [range] and all returned ranges use global UTF-8 byte offsets. The request is tied to
 * [documentVersion]; a provider must reject it when the supplied snapshot has a different
 * document identity or version. Providers borrow the snapshot and must not close it.
 */
class TextSegmentationRequest(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val range: TextRange,
  kinds: Set<TextSegmentationKind>,
  val maxSegments: Int = 100_000,
  val options: TextBoundaryOptions = TextBoundaryOptions(),
) {
  val kinds: Set<TextSegmentationKind> =
    Collections.unmodifiableSet(if (kinds.isEmpty()) emptySet() else HashSet(kinds))

  init {
    require(this.kinds.isNotEmpty())
    require(maxSegments in 1..MAX_SEGMENTS)
  }

  companion object {
    const val MAX_SEGMENTS = 1_000_000
    const val MAX_CONTEXT_BYTES = 1024 * 1024
  }
}

/**
 * Provides Unicode grapheme, word and code-subword boundaries over immutable document snapshots.
 *
 * Implementations should use a Unicode-conformant segmentation engine for grapheme/word
 * boundaries, then apply deterministic code-subword rules (camelCase, PascalCase, snake_case,
 * kebab-case, acronym and digit transitions). They must operate on bounded snapshot reads, honor
 * cancellation, and report PARTIAL/TRUNCATED rather than claiming complete coverage.
 */
interface TextBoundaryProvider {
  val id: String
  val priority: Int get() = 0
  val capabilities: TextBoundaryCapabilities

  suspend fun segment(
    snapshot: DocumentSnapshot,
    request: TextSegmentationRequest,
  ): TextSegmentationResult
}

enum class DelimiterDirection {
  FORWARD,
  BACKWARD,
  AT_OPENING,
  AT_CLOSING,
}

/** Evidence level used to resolve a delimiter pair at the requested document revision. */
enum class DelimiterMatchPrecision {
  /** Delimiters were confirmed by a current syntax tree or equivalent structural representation. */
  STRUCTURAL,
  /** Delimiters were confirmed by lexical/token context. */
  LEXICAL,
  /** Delimiters were found using bounded textual fallback without lexical context. */
  FALLBACK,
}

/**
 * A delimiter pair supplied by the caller or language profile.
 *
 * Delimiters may contain multiple Unicode scalars. Symmetric pairs (quotes/backticks) are
 * represented by identical opening and closing strings; escaping and lexical context are handled
 * by the provider according to the request.
 */
data class DelimiterPair(
  val id: String,
  val opening: String,
  val closing: String,
) {
  init {
    require(id.isNotBlank())
    require(opening.isNotEmpty())
    require(closing.isNotEmpty())
    require(opening.isWellFormedUtf16() && closing.isWellFormedUtf16()) {
      "Delimiters must not contain unpaired UTF-16 surrogates"
    }
  }

  val isSymmetric: Boolean get() = opening == closing
}

class DelimiterMatchRequest(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val offset: TextOffset,
  val searchRange: TextRange,
  pairs: List<DelimiterPair>,
  val maxScanBytes: Int = 256 * 1024,
  val ignoreEscaped: Boolean = true,
  /** Require lexical/AST context; providers without it must decline instead of returning fallback matches. */
  val requireLexicalContext: Boolean = true,
) {
  val pairs: List<DelimiterPair> = Collections.unmodifiableList(ArrayList(pairs))

  init {
    require(this.pairs.isNotEmpty() && this.pairs.size <= MAX_DELIMITER_PAIRS)
    require(this.pairs.map(DelimiterPair::id).distinct().size == this.pairs.size) {
      "Delimiter pair IDs must be unique"
    }
    require(maxScanBytes in 1..MAX_SCAN_BYTES)
    require(offset.byteOffset in searchRange.start.byteOffset..searchRange.end.byteOffset)
  }

  companion object {
    const val MAX_SCAN_BYTES = 16 * 1024 * 1024
    const val MAX_DELIMITER_PAIRS = 256
  }
}

/** A validated opening/closing delimiter match from one document revision. */
data class DelimiterMatch(
  val providerId: String,
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val pair: DelimiterPair,
  val openingRange: TextRange,
  val closingRange: TextRange,
  val direction: DelimiterDirection,
  val nestingDepth: Int,
  val precision: DelimiterMatchPrecision = DelimiterMatchPrecision.FALLBACK,
) {
  init {
    require(providerId.isNotBlank())
    require(!openingRange.isEmpty && !closingRange.isEmpty)
    require(openingRange.end.byteOffset <= closingRange.start.byteOffset)
    require(nestingDepth >= 0)
  }
}

/**
 * Optional delimiter matcher. Keep this separate from [TextBoundaryProvider] so providers that
 * only implement Unicode segmentation do not falsely advertise syntax-aware delimiter matching.
 */
interface DelimiterMatchingProvider {
  val id: String
  val priority: Int get() = 0

  suspend fun match(
    snapshot: DocumentSnapshot,
    request: DelimiterMatchRequest,
  ): DelimiterMatch?
}

enum class TextObjectKind {
  QUOTE,
  DELIMITER,
  PARAMETER,
  EXPRESSION,
  STATEMENT,
  BLOCK,
  FUNCTION,
  COMMENT,
  LINE,
}

enum class TextObjectSelectionMode {
  INNER,
  OUTER,
}

enum class TextObjectPrecision {
  /** Resolved from a current syntax tree or equivalent structural representation. */
  STRUCTURAL,
  /** Resolved from lexical/token context without a complete syntax tree. */
  LEXICAL,
  /** Resolved using a documented delimiter/line fallback. */
  FALLBACK,
}

class TextObjectRequest(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val offset: TextOffset,
  kinds: Set<TextObjectKind>,
  val maxNestingDepth: Int = 128,
  val maxScanBytes: Int = 256 * 1024,
  val includeInner: Boolean = true,
  val includeOuter: Boolean = true,
) {
  val kinds: Set<TextObjectKind> =
    Collections.unmodifiableSet(if (kinds.isEmpty()) emptySet() else HashSet(kinds))

  init {
    require(this.kinds.isNotEmpty())
    require(maxNestingDepth in 1..MAX_NESTING_DEPTH)
    require(maxScanBytes in 1..DelimiterMatchRequest.MAX_SCAN_BYTES)
    require(includeInner || includeOuter)
  }

  companion object {
    const val MAX_NESTING_DEPTH = 4_096
  }
}

/** Inner/outer selection for one text object at the requested caret. */
data class TextObjectSelection(
  val kind: TextObjectKind,
  val mode: TextObjectSelectionMode,
  val range: TextRange,
  val contentRange: TextRange,
  val nestingDepth: Int,
  val precision: TextObjectPrecision,
  /** Optional syntax-tree revision; null for providers without a revisioned syntax tree. */
  val syntaxRevision: Long? = null,
) {
  init {
    require(!range.isEmpty)
    require(contentRange.start.byteOffset >= range.start.byteOffset)
    require(contentRange.end.byteOffset <= range.end.byteOffset)
    require(nestingDepth >= 0)
    require(syntaxRevision == null || syntaxRevision >= 0L)
    if (mode == TextObjectSelectionMode.INNER) {
      require(range == contentRange) {
        "An INNER selection's selected range must equal its content range"
      }
    }
  }
}

class TextObjectResult(
  val providerId: String,
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val requestedOffset: TextOffset,
  selections: List<TextObjectSelection>,
) {
  val selections: List<TextObjectSelection> =
    Collections.unmodifiableList(ArrayList(selections))

  init {
    require(providerId.isNotBlank())
    require(this.selections.distinctBy {
      Triple(it.kind, it.mode, it.range)
    }.size == this.selections.size) {
      "Text-object results must not contain duplicate selections"
    }
    require(this.selections.all { selection ->
      requestedOffset.byteOffset in
        selection.range.start.byteOffset..selection.range.end.byteOffset
    }) { "Every text-object selection must contain the requested caret offset" }
    require(this.selections.zipWithNext().all { (inner, outer) ->
      inner.range.start.byteOffset >= outer.range.start.byteOffset &&
        inner.range.end.byteOffset <= outer.range.end.byteOffset &&
        inner.range.length <= outer.range.length
    }) { "Text-object selections must be nested and ordered from inner to outer" }
  }
}

/**
 * Resolves syntax-aware or fallback text objects for structural selection and modal editing.
 *
 * Providers borrow the immutable snapshot. Results must be tied to the snapshot's exact document
 * identity/version; stale syntax revisions must not be returned as current selections.
 */
class TextObjectCapabilities(kinds: Set<TextObjectKind>) {
  val kinds: Set<TextObjectKind> =
    Collections.unmodifiableSet(if (kinds.isEmpty()) emptySet() else HashSet(kinds))

  fun supports(kind: TextObjectKind): Boolean = kind in kinds
}

interface TextObjectProvider {
  val id: String
  val priority: Int get() = 0
  val capabilities: TextObjectCapabilities

  suspend fun resolve(
    snapshot: DocumentSnapshot,
    request: TextObjectRequest,
  ): TextObjectResult
}
