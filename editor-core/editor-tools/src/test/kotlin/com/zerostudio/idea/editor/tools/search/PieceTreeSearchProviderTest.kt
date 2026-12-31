package com.zerostudio.idea.editor.tools.search

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.features.SearchOptions
import com.zerostudio.idea.editor.api.features.SearchQuery
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceTreeSearchProviderTest {
  @Test
  fun findsMatchesAcrossBoundedOverlappingWindowsWithUtf8Offsets() = runBlocking {
    val content = "prefix 😀 needle suffix\n" + "a".repeat(80) + "needle end"
    val document = newDocument(content)
    try {
      val provider = PieceTreeSearchProvider(document, windowBytes = 64, overlapBytes = 16)
      val matches = provider.findAll(SearchQuery("needle"))
      assertEquals(2, matches.size)
      assertEquals("needle", matches[0].matchedText)
      assertEquals(
        content.substring(0, content.indexOf("needle")).toByteArray(Charsets.UTF_8).size.toLong(),
        matches[0].range.start.byteOffset,
      )
    } finally {
      document.close()
    }
  }

  @Test
  fun supportsWrapAroundWholeWordRegexAndAtomicReplaceAll() = runBlocking {
    val document = newDocument("foo foobar foo\nFOO")
    try {
      val provider = PieceTreeSearchProvider(document)
      val wholeWord = provider.findAll(
        SearchQuery("foo", SearchOptions(caseSensitive = true, wholeWord = true)),
      )
      assertEquals(2, wholeWord.size)

      val wrapped = provider.findNext(
        SearchQuery("FOO", SearchOptions(caseSensitive = true, wrapAround = true)),
        from = TextOffset(document.byteLength),
      )
      assertNotNull(wrapped)
      assertEquals("FOO", wrapped!!.matchedText)

      val replacedCount = provider.replaceAll(
        SearchQuery("foo", SearchOptions(caseSensitive = false, wholeWord = true)),
        "bar",
      )
      assertEquals(3L, replacedCount)
      val fullText = document.snapshot().use { s ->
        s.read(TextRange(TextOffset(0L), TextOffset(s.byteLength)), 1024).text
      }
      assertEquals("bar foobar bar\nbar", fullText)

      assertNull(provider.findNext(SearchQuery(""), TextOffset(0L)))
      assertTrue(provider.findAll(SearchQuery("nope")).isEmpty())
    } finally {
      document.close()
    }
  }

  private fun newDocument(text: String) = PieceTreeEditorDocument(
    id = DocumentId("search-tool-test"),
    storage = PieceTreeDocumentBuffer.fromText(text),
    saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
  )
}