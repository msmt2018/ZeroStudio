package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DocumentPageIndexTest {
  private val id = DocumentId("page-index")
  private val version = DocumentVersion(3)
  private fun page(index: Long, start: Long, end: Long) =
    DocumentPageDescriptor(id, version, index, TextRange(TextOffset(start), TextOffset(end)))

  @Test fun locatesPagesAtHalfOpenByteBoundariesUsingLongOffsets() {
    val base = 5_000_000_000L
    val index = DocumentPageIndex(id, version, base + 30, listOf(
      page(0, 0, base), page(1, base, base + 10), page(2, base + 10, base + 30)))
    assertEquals(0L, index.pageAt(TextOffset(base - 1))!!.pageIndex)
    assertEquals(1L, index.pageAt(TextOffset(base))!!.pageIndex)
    assertEquals(2L, index.pageAt(TextOffset(base + 10))!!.pageIndex)
    assertNull(index.pageAt(TextOffset(base + 30)))
  }

  @Test fun rangeQueryIsBoundedAndUsesHalfOpenSemantics() {
    val index = DocumentPageIndex(id, version, 40, listOf(page(0, 0, 10), page(1, 10, 20),
      page(2, 20, 30), page(3, 30, 40)))
    assertEquals(listOf(1L, 2L), index.pagesIntersecting(TextRange(TextOffset(10), TextOffset(30)))
      .map { it.pageIndex })
    assertEquals(1, index.pagesIntersecting(TextRange(TextOffset(5), TextOffset(40)), maxResults = 1).size)
  }

  @Test fun rejectsGapsForeignVersionsAndIncompleteExtent() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentPageIndex(id, version, 20, listOf(page(0, 0, 10), page(1, 11, 20)))
    }
    assertThrows(IllegalArgumentException::class.java) {
      DocumentPageIndex(id, version, 20, listOf(page(0, 0, 10)))
    }
    assertThrows(IllegalArgumentException::class.java) {
      DocumentPageIndex(id, version, 10, listOf(DocumentPageDescriptor(id, DocumentVersion(4), 0,
        TextRange(TextOffset(0), TextOffset(10)))))
    }
  }

  @Test fun emptyDocumentHasNoMaterializedPages() {
    val index = DocumentPageIndex(id, version, 0, emptyList())
    assertNull(index.pageAt(TextOffset(0)))
    assertEquals(emptyList<DocumentPageDescriptor>(), index.pagesIntersecting(TextRange(TextOffset(0), TextOffset(0))))
  }
}
