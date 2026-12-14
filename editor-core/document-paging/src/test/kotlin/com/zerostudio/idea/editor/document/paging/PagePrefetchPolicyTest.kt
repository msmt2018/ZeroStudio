package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertEquals
import org.junit.Test

class PagePrefetchPolicyTest {
  @Test fun forwardAndBackwardPrefetchRespectBoundsAndDirection() {
    val policy = PagePrefetchPolicy(3)
    assertEquals(listOf(5L, 6L, 7L), policy.plan(4L, PagePrefetchDemand.Direction.FORWARD, 8L))
    assertEquals(listOf(3L, 2L, 1L), policy.plan(4L, PagePrefetchDemand.Direction.BACKWARD, 8L))
    assertEquals(listOf(1L, 0L), policy.plan(2L, PagePrefetchDemand.Direction.BACKWARD, 3L))
  }

  @Test fun neutralDirectionAlternatesNearAnchorAndClampsAtEdges() {
    val policy = PagePrefetchPolicy(4)
    assertEquals(listOf(3L, 1L, 4L, 0L), policy.plan(2L, PagePrefetchDemand.Direction.NONE, 5L))
    assertEquals(listOf(1L, 2L), policy.plan(0L, PagePrefetchDemand.Direction.NONE, 3L))
  }

  @Test fun zeroBudgetOrOutOfRangeAnchorProducesNoDemand() {
    assertEquals(emptyList<Long>(), PagePrefetchPolicy(0).plan(0L, PagePrefetchDemand.Direction.FORWARD, 5L))
    assertEquals(emptyList<Long>(), PagePrefetchPolicy(2).plan(5L, PagePrefetchDemand.Direction.FORWARD, 5L))
  }

  @Test fun prefetchWindowHasAHardMaximum() {
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      PagePrefetchPolicy(PagePrefetchPolicy.MAXIMUM_PREFETCH_PAGES + 1)
    }
  }

  @Test fun neutralDirectionHandlesLongMaxExtentWithoutOverflow() {
    val anchor = Long.MAX_VALUE - 2L
    assertEquals(
      listOf(anchor + 1L, anchor - 1L, anchor + 2L),
      PagePrefetchPolicy(3).plan(anchor, PagePrefetchDemand.Direction.NONE, Long.MAX_VALUE),
    )
  }
}
