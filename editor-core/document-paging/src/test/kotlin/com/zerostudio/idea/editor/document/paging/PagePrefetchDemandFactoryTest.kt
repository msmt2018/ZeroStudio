package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class PagePrefetchDemandFactoryTest {
  @Test fun demandIsRevisionFencedAndDirectionOrdered() {
    val id = DocumentId("factory-doc")
    val version = DocumentVersion(7)
    val index = DocumentPageIndex(id, version, 40L, (0L..3L).map { page ->
      DocumentPageDescriptor(id, version, page, TextRange(TextOffset(page * 10), TextOffset((page + 1) * 10)))
    })
    val factory = PagePrefetchDemandFactory(PagePrefetchPolicy(3))

    val forward = factory.create(index, 0L, PagePrefetchDemand.Direction.FORWARD, 21L)
    assertEquals(id, forward.documentId)
    assertEquals(version, forward.documentVersion)
    assertEquals(listOf(1L, 2L, 3L), forward.pageIndices)

    val backward = factory.create(index, 3L, PagePrefetchDemand.Direction.BACKWARD, 22L)
    assertEquals(listOf(2L, 1L, 0L), backward.pageIndices)
  }

  @Test fun neutralDirectionIsNormalizedToContractPriorityOrder() {
    val id = DocumentId("factory-doc")
    val version = DocumentVersion(7)
    val index = DocumentPageIndex(id, version, 40L, (0L..3L).map { page ->
      DocumentPageDescriptor(id, version, page, TextRange(TextOffset(page * 10), TextOffset((page + 1) * 10)))
    })
    val demand = PagePrefetchDemandFactory(PagePrefetchPolicy(3))
      .create(index, 1L, PagePrefetchDemand.Direction.NONE, 23L)
    assertEquals(listOf(0L, 2L, 3L), demand.pageIndices)
  }

  @Test fun edgeAnchorProducesBoundedEmptyDemand() {
    val id = DocumentId("empty-doc")
    val index = DocumentPageIndex(id, DocumentVersion(0), 0L, emptyList())
    val demand = PagePrefetchDemandFactory(PagePrefetchPolicy(5))
      .create(index, 0L, PagePrefetchDemand.Direction.NONE, 0L)
    assertEquals(emptyList<Long>(), demand.pageIndices)
    assertEquals(1, demand.maxPages)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsAnchorOutsidePageExtent() {
    val id = DocumentId("factory-doc")
    val version = DocumentVersion(1)
    val index = DocumentPageIndex(id, version, 10L, listOf(
      DocumentPageDescriptor(id, version, 0L, TextRange(TextOffset(0L), TextOffset(10L))),
    ))
    PagePrefetchDemandFactory(PagePrefetchPolicy(2))
      .create(index, 1L, PagePrefetchDemand.Direction.FORWARD, 0L)
  }
}
