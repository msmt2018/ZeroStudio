package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PagePrefetchDemandTest {
  @Test fun acceptsUniqueDirectionOrderedBoundedIndices() {
    val demand = PagePrefetchDemand(DocumentId("d"), DocumentVersion(1), 4L, 3L,
      listOf(4L, 5L), PagePrefetchDemand.Direction.FORWARD, 2)
    assertEquals(2, demand.pageIndices.size)
  }

  @Test fun rejectsDuplicatesWrongOrderAndOverBudget() {
    assertThrows(IllegalArgumentException::class.java) {
      PagePrefetchDemand(DocumentId("d"), DocumentVersion(1), 1L, 2L,
        listOf(3L, 3L), PagePrefetchDemand.Direction.FORWARD, 2)
    }
    assertThrows(IllegalArgumentException::class.java) {
      PagePrefetchDemand(DocumentId("d"), DocumentVersion(1), 1L, 2L,
        listOf(4L, 3L), PagePrefetchDemand.Direction.FORWARD, 2)
    }
    assertThrows(IllegalArgumentException::class.java) {
      PagePrefetchDemand(DocumentId("d"), DocumentVersion(1), 1L, 2L,
        listOf(3L, 4L), PagePrefetchDemand.Direction.FORWARD, 1)
    }
  }
}
