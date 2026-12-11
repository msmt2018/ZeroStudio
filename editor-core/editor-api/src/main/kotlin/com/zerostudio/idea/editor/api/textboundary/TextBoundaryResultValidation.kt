package com.zerostudio.idea.editor.api.textboundary

import java.nio.charset.StandardCharsets

/**
 * Validates a segmentation result against the request that produced it.
 *
 * Call this at the provider boundary before publishing results to editor state, caches or UI.
 * It prevents a provider from leaking stale results, returning unrequested granularities, or
 * silently exceeding the caller's memory/result budget.
 */
fun TextSegmentationResult.requireMatches(
  request: TextSegmentationRequest,
): TextSegmentationResult {
  require(documentId == request.documentId) {
    "Segmentation result belongs to a different document"
  }
  require(documentVersion == request.documentVersion) {
    "Segmentation result belongs to a stale document version"
  }
  require(requestedRange == request.range) {
    "Segmentation result does not cover the requested range"
  }
  require(segments.size <= request.maxSegments) {
    "Segmentation result exceeds the requested segment budget"
  }
  require(segments.all { it.kind in request.kinds }) {
    "Segmentation result contains an unrequested granularity"
  }

  when (completeness) {
    TextSegmentationCompleteness.COMPLETE -> Unit
    TextSegmentationCompleteness.PARTIAL -> require(segments.size < request.maxSegments) {
      "A result stopped at the explicit segment budget must be marked TRUNCATED"
    }
    TextSegmentationCompleteness.TRUNCATED -> require(segments.size == request.maxSegments) {
      "A TRUNCATED result must consume the explicit segment budget"
    }
  }
  return this
}

/**
 * Validates a delimiter match against its originating request.
 *
 * Range lengths are checked in UTF-8 bytes because public document offsets are byte offsets,
 * whereas the supplied delimiter strings are Kotlin UTF-16 strings.
 */
fun DelimiterMatch.requireMatches(request: DelimiterMatchRequest): DelimiterMatch {
  require(documentId == request.documentId) {
    "Delimiter match belongs to a different document"
  }
  require(documentVersion == request.documentVersion) {
    "Delimiter match belongs to a stale document version"
  }
  require(pair in request.pairs) {
    "Delimiter match used a pair that was not requested"
  }
  if (request.requireLexicalContext) {
    require(precision != DelimiterMatchPrecision.FALLBACK) {
      "The request requires lexical or structural delimiter evidence"
    }
  }

  val searchStart = request.searchRange.start.byteOffset
  val searchEnd = request.searchRange.end.byteOffset
  require(
    openingRange.start.byteOffset >= searchStart &&
      closingRange.end.byteOffset <= searchEnd,
  ) {
    "Delimiter match is outside the requested search range"
  }

  val openingBytes = pair.opening.toByteArray(StandardCharsets.UTF_8).size.toLong()
  val closingBytes = pair.closing.toByteArray(StandardCharsets.UTF_8).size.toLong()
  require(openingRange.length == openingBytes) {
    "Opening delimiter range does not match its UTF-8 byte length"
  }
  require(closingRange.length == closingBytes) {
    "Closing delimiter range does not match its UTF-8 byte length"
  }

  when (direction) {
    DelimiterDirection.AT_OPENING -> require(
      request.offset.byteOffset in
        openingRange.start.byteOffset until openingRange.end.byteOffset,
    ) { "AT_OPENING requests must resolve the opening delimiter at the caret" }
    DelimiterDirection.AT_CLOSING -> require(
      request.offset.byteOffset in
        closingRange.start.byteOffset until closingRange.end.byteOffset,
    ) { "AT_CLOSING requests must resolve the closing delimiter at the caret" }
    DelimiterDirection.FORWARD,
    DelimiterDirection.BACKWARD,
    -> Unit
  }
  return this
}

/**
 * Validates a text-object result against the requested object kinds, selection modes and budgets.
 *
 * Providers must run this before exposing a result to selection-expansion or modal-editing
 * commands. The validation deliberately does not infer syntax correctness; that remains the
 * responsibility of the provider and its version-bound parser/lexical input.
 */
fun TextObjectResult.requireMatches(request: TextObjectRequest): TextObjectResult {
  require(documentId == request.documentId) {
    "Text-object result belongs to a different document"
  }
  require(documentVersion == request.documentVersion) {
    "Text-object result belongs to a stale document version"
  }
  require(requestedOffset == request.offset) {
    "Text-object result was resolved for a different caret offset"
  }
  require(selections.all { it.kind in request.kinds }) {
    "Text-object result contains an unrequested object kind"
  }
  require(selections.all { it.nestingDepth <= request.maxNestingDepth }) {
    "Text-object result exceeds the requested nesting-depth budget"
  }
  require(
    request.includeInner ||
      selections.none { it.mode == TextObjectSelectionMode.INNER },
  ) { "Text-object result contains an unrequested INNER selection" }
  require(
    request.includeOuter ||
      selections.none { it.mode == TextObjectSelectionMode.OUTER },
  ) { "Text-object result contains an unrequested OUTER selection" }
  return this
}
