package com.zerostudio.idea.editor.api.textboundary

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class TextBoundaryResultValidationTest {
  private val documentId = DocumentId("document")
  private val version = DocumentVersion(12L)

  @Test
  fun acceptsSegmentationResultWithinRequestedGranularityAndBudget() {
    val request = segmentationRequest()
    val result = TextSegmentationResult(
      providerId = "unicode-provider",
      documentId = documentId,
      documentVersion = version,
      requestedRange = request.range,
      segments = listOf(
        TextSegment(
          TextRange(TextOffset(0L), TextOffset(4L)),
          TextSegmentationKind.GRAPHEME,
        ),
      ),
      completeness = TextSegmentationCompleteness.COMPLETE,
    )

    assertSame(result, result.requireMatches(request))
  }

  @Test
  fun rejectsSegmentationResultForStaleRevision() {
    val request = segmentationRequest()
    val result = TextSegmentationResult(
      providerId = "unicode-provider",
      documentId = documentId,
      documentVersion = DocumentVersion(11L),
      requestedRange = request.range,
      segments = emptyList(),
      completeness = TextSegmentationCompleteness.COMPLETE,
    )

    assertThrows(IllegalArgumentException::class.java) {
      result.requireMatches(request)
    }
  }

  @Test
  fun rejectsUnrequestedGranularityAndBudgetOverflow() {
    val request = segmentationRequest(maxSegments = 1)
    val unrequestedKind = TextSegmentationResult(
      "provider",
      documentId,
      version,
      request.range,
      listOf(
        TextSegment(
          TextRange(TextOffset(0L), TextOffset(1L)),
          TextSegmentationKind.WORD,
        ),
      ),
      TextSegmentationCompleteness.COMPLETE,
    )
    assertThrows(IllegalArgumentException::class.java) {
      unrequestedKind.requireMatches(request)
    }

    val overBudget = TextSegmentationResult(
      "provider",
      documentId,
      version,
      request.range,
      listOf(
        TextSegment(
          TextRange(TextOffset(0L), TextOffset(1L)),
          TextSegmentationKind.GRAPHEME,
        ),
        TextSegment(
          TextRange(TextOffset(1L), TextOffset(2L)),
          TextSegmentationKind.GRAPHEME,
        ),
      ),
      TextSegmentationCompleteness.COMPLETE,
    )
    assertThrows(IllegalArgumentException::class.java) {
      overBudget.requireMatches(request)
    }
  }

  @Test
  fun truncatedSegmentationMustConsumeTheExplicitBudget() {
    val request = segmentationRequest(maxSegments = 2)
    val result = TextSegmentationResult(
      "provider",
      documentId,
      version,
      request.range,
      listOf(
        TextSegment(
          TextRange(TextOffset(0L), TextOffset(1L)),
          TextSegmentationKind.GRAPHEME,
        ),
      ),
      TextSegmentationCompleteness.TRUNCATED,
      continuationOffset = TextOffset(1L),
    )

    assertThrows(IllegalArgumentException::class.java) {
      result.requireMatches(request)
    }
  }

  @Test
  fun acceptsDelimiterMatchWithUtf8ByteRanges() {
    val pair = DelimiterPair("brace", "{", "}")
    val request = DelimiterMatchRequest(
      documentId = documentId,
      documentVersion = version,
      offset = TextOffset(0L),
      searchRange = TextRange(TextOffset(0L), TextOffset(8L)),
      pairs = listOf(pair),
    )
    val match = DelimiterMatch(
      providerId = "syntax-provider",
      documentId = documentId,
      documentVersion = version,
      pair = pair,
      openingRange = TextRange(TextOffset(0L), TextOffset(1L)),
      closingRange = TextRange(TextOffset(7L), TextOffset(8L)),
      direction = DelimiterDirection.AT_OPENING,
      nestingDepth = 0,
      precision = DelimiterMatchPrecision.STRUCTURAL,
    )

    assertSame(match, match.requireMatches(request))
  }


  @Test
  fun delimiterValidationRequiresEvidenceWhenRequested() {
    val pair = DelimiterPair("bracket", "[", "]")
    val strictRequest = DelimiterMatchRequest(
      documentId,
      version,
      TextOffset(0L),
      TextRange(TextOffset(0L), TextOffset(6L)),
      listOf(pair),
      requireLexicalContext = true,
    )
    val fallback = DelimiterMatch(
      "text-fallback",
      documentId,
      version,
      pair,
      TextRange(TextOffset(0L), TextOffset(1L)),
      TextRange(TextOffset(5L), TextOffset(6L)),
      DelimiterDirection.AT_OPENING,
      0,
      DelimiterMatchPrecision.FALLBACK,
    )
    assertThrows(IllegalArgumentException::class.java) {
      fallback.requireMatches(strictRequest)
    }

    val lexical = fallback.copy(precision = DelimiterMatchPrecision.LEXICAL)
    assertSame(lexical, lexical.requireMatches(strictRequest))

    val permissiveRequest = DelimiterMatchRequest(
      documentId,
      version,
      TextOffset(0L),
      TextRange(TextOffset(0L), TextOffset(6L)),
      listOf(pair),
      requireLexicalContext = false,
    )
    assertSame(fallback, fallback.requireMatches(permissiveRequest))
  }

  @Test
  fun delimiterValidationRejectsUnrequestedPairAndIncorrectUtf8Length() {
    val requestedPair = DelimiterPair("paren", "(", ")")
    val otherPair = DelimiterPair("brace", "{", "}")
    val request = DelimiterMatchRequest(
      documentId,
      version,
      TextOffset(0L),
      TextRange(TextOffset(0L), TextOffset(8L)),
      listOf(requestedPair),
    )
    val wrongPair = DelimiterMatch(
      "provider",
      documentId,
      version,
      otherPair,
      TextRange(TextOffset(0L), TextOffset(1L)),
      TextRange(TextOffset(7L), TextOffset(8L)),
      DelimiterDirection.AT_OPENING,
      0,
    )
    assertThrows(IllegalArgumentException::class.java) {
      wrongPair.requireMatches(request)
    }

    val multibytePair = DelimiterPair("angle", "«", "»")
    val multibyteRequest = DelimiterMatchRequest(
      documentId,
      version,
      TextOffset(0L),
      TextRange(TextOffset(0L), TextOffset(8L)),
      listOf(multibytePair),
    )
    val invalidByteRange = DelimiterMatch(
      "provider",
      documentId,
      version,
      multibytePair,
      TextRange(TextOffset(0L), TextOffset(1L)),
      TextRange(TextOffset(6L), TextOffset(7L)),
      DelimiterDirection.AT_OPENING,
      0,
      DelimiterMatchPrecision.STRUCTURAL,
    )
    assertThrows(IllegalArgumentException::class.java) {
      invalidByteRange.requireMatches(multibyteRequest)
    }
  }

  @Test
  fun textObjectValidationEnforcesRequestedKindsModesAndDepth() {
    val request = TextObjectRequest(
      documentId = documentId,
      documentVersion = version,
      offset = TextOffset(2L),
      kinds = setOf(TextObjectKind.EXPRESSION),
      maxNestingDepth = 2,
      includeInner = true,
      includeOuter = false,
    )
    val valid = TextObjectResult(
      "ast-provider",
      documentId,
      version,
      TextOffset(2L),
      listOf(
        TextObjectSelection(
          kind = TextObjectKind.EXPRESSION,
          mode = TextObjectSelectionMode.INNER,
          range = TextRange(TextOffset(2L), TextOffset(3L)),
          contentRange = TextRange(TextOffset(2L), TextOffset(3L)),
          nestingDepth = 1,
          precision = TextObjectPrecision.STRUCTURAL,
          syntaxRevision = 5L,
        ),
      ),
    )
    assertSame(valid, valid.requireMatches(request))

    val outer = TextObjectResult(
      "ast-provider",
      documentId,
      version,
      TextOffset(2L),
      listOf(
        TextObjectSelection(
          kind = TextObjectKind.EXPRESSION,
          mode = TextObjectSelectionMode.OUTER,
          range = TextRange(TextOffset(1L), TextOffset(4L)),
          contentRange = TextRange(TextOffset(2L), TextOffset(3L)),
          nestingDepth = 1,
          precision = TextObjectPrecision.STRUCTURAL,
          syntaxRevision = 5L,
        ),
      ),
    )
    assertThrows(IllegalArgumentException::class.java) {
      outer.requireMatches(request)
    }
  }

  private fun segmentationRequest(maxSegments: Int = 10) = TextSegmentationRequest(
    documentId = documentId,
    documentVersion = version,
    range = TextRange(TextOffset(0L), TextOffset(8L)),
    kinds = setOf(TextSegmentationKind.GRAPHEME),
    maxSegments = maxSegments,
  )
}
