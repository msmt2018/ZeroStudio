package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class ViewportPageDemandAdapterTest {
  @Test
  fun excludesEveryVisiblePageFromSpeculativeDemand() {
    val index = index(pageCount = 6)
    val adapter = adapter(maximumPrefetchPages = 5)

    val demand = adapter.createDemand(
      index = index,
      visibleRange = TextRange(offset(10L), offset(30L)),
      direction = PagePrefetchDemand.Direction.FORWARD,
      generation = 7L,
    )

    assertEquals(1L, demand.anchorPageIndex)
    assertEquals(listOf(3L, 4L, 5L), demand.pageIndices)
    assertEquals(7L, demand.generation)
  }

  @Test
  fun viewportAtEofUsesLastPageAsAnchor() {
    val demand = adapter(maximumPrefetchPages = 4).createDemand(
      index = index(pageCount = 5),
      visibleRange = TextRange(offset(50L), offset(50L)),
      direction = PagePrefetchDemand.Direction.BACKWARD,
      generation = 8L,
    )

    assertEquals(4L, demand.anchorPageIndex)
    assertEquals(listOf(3L, 2L, 1L, 0L), demand.pageIndices)
  }

  @Test
  fun emptyDocumentProducesEmptyDemandWithoutInventingPage() {
    val empty = DocumentPageIndex(
      documentId = DocumentId("empty"),
      documentVersion = DocumentVersion(1L),
      documentByteLength = 0L,
      pages = emptyList(),
    )

    val demand = adapter(maximumPrefetchPages = 3).createDemand(
      empty,
      TextRange(offset(0L), offset(0L)),
      PagePrefetchDemand.Direction.NONE,
      1L,
    )

    assertEquals(0L, demand.anchorPageIndex)
    assertEquals(emptyList<Long>(), demand.pageIndices)
  }

  @Test
  fun visibleRangeCannotExceedIndexedExtent() {
    val adapter = adapter(maximumPrefetchPages = 2)
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      adapter.createDemand(
        index(pageCount = 2),
        TextRange(offset(0L), offset(21L)),
        PagePrefetchDemand.Direction.FORWARD,
        1L,
      )
    }
  }

  private fun adapter(maximumPrefetchPages: Int) = ViewportPageDemandAdapter(
    demandFactory = PagePrefetchDemandFactory(PagePrefetchPolicy(maximumPrefetchPages)),
    maximumVisiblePages = 8,
  )

  private fun index(pageCount: Int): DocumentPageIndex {
    val id = DocumentId("viewport")
    val version = DocumentVersion(3L)
    val pages = (0 until pageCount).map { page ->
      DocumentPageDescriptor(
        documentId = id,
        documentVersion = version,
        pageIndex = page.toLong(),
        byteRange = TextRange(offset(page * 10L), offset((page + 1L) * 10L)),
      )
    }
    return DocumentPageIndex(id, version, pageCount * 10L, pages)
  }

  private fun offset(value: Long) = com.zerostudio.idea.editor.api.model.TextOffset(value)
}
