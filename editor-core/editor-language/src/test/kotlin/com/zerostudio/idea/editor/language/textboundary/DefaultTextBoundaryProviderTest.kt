package com.zerostudio.idea.editor.language.textboundary

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.textboundary.DelimiterDirection
import com.zerostudio.idea.editor.api.textboundary.DelimiterMatchRequest
import com.zerostudio.idea.editor.api.textboundary.DelimiterPair
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationCompleteness
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationKind
import com.zerostudio.idea.editor.api.textboundary.TextSegmentationRequest
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DefaultTextBoundaryProviderTest {
  @Test
  fun splitsCodeSubwordsForCamelAcronymSnakeAndDigits() = runBlocking {
    val text = "HTTPServer_parseV2Item"
    val document = newDocument(text)
    val snapshot = document.snapshot()
    try {
      val provider = DefaultTextBoundaryProvider()
      val result = provider.segment(
        snapshot,
        TextSegmentationRequest(
          documentId = snapshot.documentId,
          documentVersion = snapshot.version,
          range = TextRange(TextOffset(0L), TextOffset(snapshot.byteLength)),
          kinds = setOf(TextSegmentationKind.SUBWORD),
        ),
      )

      assertEquals(TextSegmentationCompleteness.COMPLETE, result.completeness)
      val tokens = result.segments.map { seg ->
        text.substring(seg.range.start.byteOffset.toInt(), seg.range.end.byteOffset.toInt())
      }
      assertEquals(listOf("HTTP", "Server", "parse", "V", "2", "Item"), tokens)
    } finally {
      snapshot.close()
      document.close()
    }
  }

  @Test
  fun delimiterMatcherHandlesNestingAndRespectsLexicalRequirement() = runBlocking {
    val text = "fun f() { val x = (1 + (2)) }"
    val document = newDocument(text)
    val snapshot = document.snapshot()
    try {
      val pair = DelimiterPair("paren", "(", ")")
      val matcher = DefaultDelimiterMatchingProvider()

      val strict = matcher.match(
        snapshot,
        DelimiterMatchRequest(
          documentId = snapshot.documentId,
          documentVersion = snapshot.version,
          offset = TextOffset(text.indexOf("(1").toLong()),
          searchRange = TextRange(TextOffset(0L), TextOffset(snapshot.byteLength)),
          pairs = listOf(pair),
          requireLexicalContext = true,
        ),
      )
      assertNull(strict)

      val match = matcher.match(
        snapshot,
        DelimiterMatchRequest(
          documentId = snapshot.documentId,
          documentVersion = snapshot.version,
          offset = TextOffset(text.indexOf("(1").toLong()),
          searchRange = TextRange(TextOffset(0L), TextOffset(snapshot.byteLength)),
          pairs = listOf(pair),
          requireLexicalContext = false,
        ),
      )
      assertNotNull(match)
      assertEquals(DelimiterDirection.AT_OPENING, match!!.direction)
      assertEquals(text.indexOf(")) }").toLong() + 1L, match.closingRange.start.byteOffset)
    } finally {
      snapshot.close()
      document.close()
    }
  }

  private fun newDocument(text: String) = PieceTreeEditorDocument(
    id = DocumentId("boundary-test"),
    storage = PieceTreeDocumentBuffer.fromText(text),
    saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
  )
}