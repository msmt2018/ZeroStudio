package com.zerostudio.idea.editor.api.language

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SyntaxHighlightingApiTest {
  @Test
  fun acceptsVersionedTokensWithinRequestedRange() {
    val requested = TextRange(TextOffset(10), TextOffset(30))
    val result = SyntaxHighlightResult(
      documentId = DocumentId("document"),
      documentVersion = DocumentVersion(4),
      requestedRange = requested,
      tokens = listOf(
        SyntaxToken(
          range = TextRange(TextOffset(12), TextOffset(18)),
          scope = "keyword.control",
        ),
      ),
      completeness = SyntaxHighlightCompleteness.COMPLETE,
      providerId = "windbell-tsh",
      grammarId = "kotlin",
      grammarVersion = "1",
      profileRevision = 3,
      treeRevision = 8,
    )

    assertEquals(DocumentVersion(4), result.documentVersion)
    assertEquals(SyntaxHighlightCompleteness.COMPLETE, result.completeness)
    assertEquals(1, result.tokens.size)
  }

  @Test
  fun rejectsTokensOutsideRequestedRange() {
    val requested = TextRange(TextOffset(10), TextOffset(30))
    assertThrows(IllegalArgumentException::class.java) {
      SyntaxHighlightResult(
        documentId = DocumentId("document"),
        documentVersion = DocumentVersion(4),
        requestedRange = requested,
        tokens = listOf(
          SyntaxToken(
            range = TextRange(TextOffset(8), TextOffset(18)),
            scope = "keyword.control",
          ),
        ),
        completeness = SyntaxHighlightCompleteness.PARTIAL,
        providerId = "windbell-tsh",
      )
    }
  }

  @Test
  fun resultDefensivelyCopiesTokenCollection() {
    val source = mutableListOf(
      SyntaxToken(
        range = TextRange(TextOffset(12), TextOffset(18)),
        scope = "keyword.control",
      ),
    )
    val result = SyntaxHighlightResult(
      documentId = DocumentId("document"),
      documentVersion = DocumentVersion(4),
      requestedRange = TextRange(TextOffset(10), TextOffset(30)),
      tokens = source,
      completeness = SyntaxHighlightCompleteness.COMPLETE,
      providerId = "windbell-tsh",
    )

    source.clear()
    assertEquals(1, result.tokens.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (result.tokens as MutableList<SyntaxToken>).clear()
    }
    assertEquals(
      true,
      result.isFor(
        SyntaxHighlightRequest(
          DocumentId("document"),
          DocumentVersion(4),
          TextRange(TextOffset(10), TextOffset(30)),
        ),
      ),
    )
  }

  @Test
  fun rejectsLateResultForAnotherDocumentVersion() {
    val result = SyntaxHighlightResult(
      documentId = DocumentId("document"),
      documentVersion = DocumentVersion(4),
      requestedRange = TextRange(TextOffset(10), TextOffset(30)),
      tokens = emptyList(),
      completeness = SyntaxHighlightCompleteness.COMPLETE,
      providerId = "windbell-tsh",
    )
    val newerRequest = SyntaxHighlightRequest(
      DocumentId("document"),
      DocumentVersion(5),
      TextRange(TextOffset(10), TextOffset(30)),
    )

    assertEquals(false, result.isFor(newerRequest))
  }

  @Test
  fun requestRequiresPositiveExecutionBudgets() {
    assertThrows(IllegalArgumentException::class.java) {
      SyntaxHighlightRequest(
        documentId = DocumentId("document"),
        documentVersion = DocumentVersion(1),
        range = TextRange(TextOffset(0), TextOffset(1)),
        maximumTokens = 0,
      )
    }
  }
}
