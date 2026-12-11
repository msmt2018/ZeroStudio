package com.zerostudio.idea.editor.api.textboundary

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextBoundaryContractsTest {
  private val documentId = DocumentId("document")
  private val version = DocumentVersion(7L)

  @Test
  fun snapshotRequestGuardRejectsDocumentAndVersionMismatch() {
    val snapshot = object : DocumentSnapshot {
      override val documentId = this@TextBoundaryContractsTest.documentId
      override val version = this@TextBoundaryContractsTest.version
      override val byteLength = 0L
      override val lineCount = 1L
      override val metadata = DocumentMetadata()

      override suspend fun readBounded(range: TextRange, maxBytes: Int) =
        TextChunk(range, "", true)

      override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset =
        throw UnsupportedOperationException()

      override suspend fun coordinateAt(
        offset: TextOffset,
        encoding: TextCoordinateEncoding,
      ): TextCoordinate = throw UnsupportedOperationException()

      override fun close() = Unit
    }

    snapshot.requireMatches(documentId, version)

    assertThrows(IllegalArgumentException::class.java) {
      snapshot.requireMatches(DocumentId("another-document"), version)
    }
    assertThrows(IllegalArgumentException::class.java) {
      snapshot.requireMatches(documentId, DocumentVersion(8L))
    }
  }

  @Test
  fun segmentationResultDefensivelyCopiesAndExposesUnmodifiableSegments() {
    val source = mutableListOf(
      TextSegment(
        TextRange(TextOffset(0L), TextOffset(4L)),
        TextSegmentationKind.GRAPHEME,
      ),
    )
    val result = TextSegmentationResult(
      providerId = "unicode",
      documentId = documentId,
      documentVersion = version,
      requestedRange = TextRange(TextOffset(0L), TextOffset(4L)),
      segments = source,
      completeness = TextSegmentationCompleteness.COMPLETE,
    )

    source.clear()

    assertEquals(1, result.segments.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (result.segments as MutableList).clear()
    }
  }

  @Test
  fun segmentationResultRejectsOverlappingOrUnsortedSegments() {
    val overlapping = listOf(
      TextSegment(TextRange(TextOffset(0L), TextOffset(3L)), TextSegmentationKind.WORD),
      TextSegment(TextRange(TextOffset(2L), TextOffset(4L)), TextSegmentationKind.WORD),
    )

    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        TextRange(TextOffset(0L), TextOffset(4L)),
        overlapping,
        TextSegmentationCompleteness.COMPLETE,
      )
    }
  }

  @Test
  fun differentSegmentationGranularitiesMayOverlap() {
    val result = TextSegmentationResult(
      "provider",
      documentId,
      version,
      TextRange(TextOffset(0L), TextOffset(8L)),
      listOf(
        TextSegment(TextRange(TextOffset(0L), TextOffset(8L)), TextSegmentationKind.WORD),
        TextSegment(TextRange(TextOffset(0L), TextOffset(3L)), TextSegmentationKind.SUBWORD),
        TextSegment(TextRange(TextOffset(3L), TextOffset(8L)), TextSegmentationKind.SUBWORD),
      ),
      TextSegmentationCompleteness.COMPLETE,
    )

    assertEquals(3, result.segments.size)
  }

  @Test
  fun sameGranularityOverlapIsRejectedEvenWhenOtherKindsAreInterleaved() {
    val segments = listOf(
      TextSegment(TextRange(TextOffset(0L), TextOffset(8L)), TextSegmentationKind.WORD),
      TextSegment(TextRange(TextOffset(0L), TextOffset(3L)), TextSegmentationKind.SUBWORD),
      TextSegment(TextRange(TextOffset(5L), TextOffset(10L)), TextSegmentationKind.WORD),
    )

    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        TextRange(TextOffset(0L), TextOffset(10L)),
        segments,
        TextSegmentationCompleteness.COMPLETE,
      )
    }
  }

  @Test
  fun requestCollectionsAreDefensivelyCopied() {
    val kinds = mutableSetOf(TextSegmentationKind.GRAPHEME)
    val request = TextSegmentationRequest(
      documentId,
      version,
      TextRange(TextOffset(0L), TextOffset(8L)),
      kinds,
    )
    kinds += TextSegmentationKind.WORD

    assertEquals(setOf(TextSegmentationKind.GRAPHEME), request.kinds)
    assertThrows(UnsupportedOperationException::class.java) {
      (request.kinds as MutableSet).clear()
    }
  }

  @Test
  fun supplementaryWordSeparatorIsAcceptedButUnpairedSurrogateIsRejected() {
    TextBoundaryOptions(wordSeparators = "🧭")

    assertThrows(IllegalArgumentException::class.java) {
      TextBoundaryOptions(wordSeparators = String(charArrayOf(0xD800.toChar())))
    }
  }

  @Test
  fun incompleteSegmentationRequiresForwardContinuationInsideRequestedRange() {
    val range = TextRange(TextOffset(10L), TextOffset(30L))

    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        range,
        emptyList(),
        TextSegmentationCompleteness.TRUNCATED,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        range,
        emptyList(),
        TextSegmentationCompleteness.PARTIAL,
        TextOffset(10L),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        range,
        emptyList(),
        TextSegmentationCompleteness.TRUNCATED,
        TextOffset(30L),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationResult(
        "provider",
        documentId,
        version,
        range,
        emptyList(),
        TextSegmentationCompleteness.TRUNCATED,
        TextOffset(31L),
      )
    }
  }

  @Test
  fun segmentationBudgetsAreBounded() {
    assertThrows(IllegalArgumentException::class.java) {
      TextBoundaryOptions(contextBytes = TextSegmentationRequest.MAX_CONTEXT_BYTES + 1)
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextSegmentationRequest(
        documentId,
        version,
        TextRange(TextOffset(0L), TextOffset(1L)),
        setOf(TextSegmentationKind.GRAPHEME),
        maxSegments = TextSegmentationRequest.MAX_SEGMENTS + 1,
      )
    }
  }

  @Test
  fun capabilitiesAreImmutableAndReportUnsupportedKindsExplicitly() {
    val source = mutableSetOf(TextSegmentationKind.GRAPHEME)
    val capabilities = TextBoundaryCapabilities(source)

    source += TextSegmentationKind.WORD

    assertTrue(capabilities.supports(TextSegmentationKind.GRAPHEME))
    assertFalse(capabilities.supports(TextSegmentationKind.WORD))
    assertThrows(UnsupportedOperationException::class.java) {
      (capabilities.kinds as MutableSet).clear()
    }
  }

  @Test
  fun delimiterRequestsRejectDuplicateIdsAndOffsetsOutsideSearchWindow() {
    val pair = DelimiterPair("parentheses", "(", ")")
    assertTrue(pair.isSymmetric.not())

    assertThrows(IllegalArgumentException::class.java) {
      DelimiterMatchRequest(
        documentId,
        version,
        TextOffset(5L),
        TextRange(TextOffset(0L), TextOffset(10L)),
        listOf(pair, pair),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      DelimiterMatchRequest(
        documentId,
        version,
        TextOffset(11L),
        TextRange(TextOffset(0L), TextOffset(10L)),
        listOf(pair),
      )
    }
  }

  @Test
  fun delimiterPairsRejectMalformedUtf16() {
    assertThrows(IllegalArgumentException::class.java) {
      DelimiterPair("invalid", String(charArrayOf(0xD800.toChar())), ")")
    }
  }

  @Test
  fun delimiterMatchRequiresOrderedNonEmptyRanges() {
    assertThrows(IllegalArgumentException::class.java) {
      DelimiterMatch(
        "syntax",
        documentId,
        version,
        DelimiterPair("braces", "{", "}"),
        TextRange(TextOffset(4L), TextOffset(4L)),
        TextRange(TextOffset(8L), TextOffset(9L)),
        DelimiterDirection.FORWARD,
        0,
      )
    }
  }

  @Test
  fun textObjectInnerRangeMustBeContainedAndInnerSelectionMustMatchContent() {
    assertThrows(IllegalArgumentException::class.java) {
      TextObjectSelection(
        TextObjectKind.BLOCK,
        TextObjectSelectionMode.OUTER,
        TextRange(TextOffset(4L), TextOffset(8L)),
        TextRange(TextOffset(3L), TextOffset(7L)),
        0,
        TextObjectPrecision.STRUCTURAL,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextObjectSelection(
        TextObjectKind.BLOCK,
        TextObjectSelectionMode.INNER,
        TextRange(TextOffset(4L), TextOffset(8L)),
        TextRange(TextOffset(5L), TextOffset(7L)),
        0,
        TextObjectPrecision.STRUCTURAL,
      )
    }
  }

  @Test
  fun textObjectResultsAreOrderedInnerToOuterAndImmutable() {
    val inner = TextObjectSelection(
      TextObjectKind.QUOTE,
      TextObjectSelectionMode.INNER,
      TextRange(TextOffset(2L), TextOffset(5L)),
      TextRange(TextOffset(2L), TextOffset(5L)),
      1,
      TextObjectPrecision.LEXICAL,
    )
    val outer = TextObjectSelection(
      TextObjectKind.BLOCK,
      TextObjectSelectionMode.OUTER,
      TextRange(TextOffset(0L), TextOffset(8L)),
      TextRange(TextOffset(1L), TextOffset(7L)),
      0,
      TextObjectPrecision.STRUCTURAL,
    )
    val source = mutableListOf(inner, outer)
    val result = TextObjectResult("tree-sitter", documentId, version, TextOffset(3L), source)

    source.clear()

    assertEquals(listOf(inner, outer), result.selections)
    assertThrows(UnsupportedOperationException::class.java) {
      (result.selections as MutableList).clear()
    }
  }

  @Test
  fun textObjectSelectionMustContainRequestedCaret() {
    val selection = TextObjectSelection(
      TextObjectKind.EXPRESSION,
      TextObjectSelectionMode.OUTER,
      TextRange(TextOffset(2L), TextOffset(8L)),
      TextRange(TextOffset(3L), TextOffset(7L)),
      0,
      TextObjectPrecision.STRUCTURAL,
    )

    assertThrows(IllegalArgumentException::class.java) {
      TextObjectResult("parser", documentId, version, TextOffset(9L), listOf(selection))
    }
  }

  @Test
  fun textObjectRequestsBoundNestingAndScanBudgets() {
    assertThrows(IllegalArgumentException::class.java) {
      TextObjectRequest(
        documentId,
        version,
        TextOffset(0L),
        setOf(TextObjectKind.BLOCK),
        maxNestingDepth = TextObjectRequest.MAX_NESTING_DEPTH + 1,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextObjectRequest(
        documentId,
        version,
        TextOffset(0L),
        setOf(TextObjectKind.BLOCK),
        maxScanBytes = DelimiterMatchRequest.MAX_SCAN_BYTES + 1,
      )
    }
  }

  @Test
  fun textObjectRequestRequiresAtLeastOneSelectionMode() {
    assertThrows(IllegalArgumentException::class.java) {
      TextObjectRequest(
        documentId,
        version,
        TextOffset(0L),
        setOf(TextObjectKind.EXPRESSION),
        includeInner = false,
        includeOuter = false,
      )
    }
  }
}
