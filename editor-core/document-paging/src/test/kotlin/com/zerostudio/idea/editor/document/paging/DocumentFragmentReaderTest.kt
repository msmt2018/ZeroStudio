package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DocumentFragmentReaderTest {
  private val documentId = DocumentId("reader-doc")
  private val version = DocumentVersion(3)
  private val descriptor = DocumentPageDescriptor(documentId, version, 0L,
    TextRange(TextOffset(0L), TextOffset(3L)))

  @Test fun readsBoundedExactVersionPageAndAccountsResidentBytes() = runBlocking {
    val page = DocumentFragmentReader().readPage(FakeSnapshot(), descriptor, 3)
    assertEquals("abc", page.text)
    assertEquals(6L, page.residentBytes)
    assertEquals(descriptor, page.descriptor)
  }

  @Test fun rejectsStaleRevisionAndIncompleteRead() = runBlocking {
    val reader = DocumentFragmentReader()
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { reader.readPage(FakeSnapshot(DocumentVersion(4)), descriptor, 3) }
    }
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { reader.readPage(FakeSnapshot(complete = false), descriptor, 3) }
    }
  }

  private class FakeSnapshot(
    override val version: DocumentVersion = DocumentVersion(3),
    private val complete: Boolean = true,
  ) : DocumentSnapshot {
    override val documentId = DocumentId("reader-doc")
    override val metadata = DocumentMetadata()
    override val byteLength = 3L
    override val lineCount = 1L
    override suspend fun readBounded(range: TextRange, maxBytes: Int) =
      TextChunk(range, "abc", complete)
    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0L)
    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding) =
      TextCoordinate(0L, 0L, encoding)
    override fun close() = Unit
  }
}
