package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageEvictionPolicyTest {
  @Test fun selectsLeastRecentlyUsedUnpinnedAndStableTieBreak() {
    val candidates = listOf(
      PageEvictionCandidate(9, 4, 50, 0),
      PageEvictionCandidate(3, 4, 50, 0),
      PageEvictionCandidate(1, 2, 20, 1),
    )
    assertEquals(3L, LeastRecentlyUsedPageEviction.selectCandidate(candidates))
  }

  @Test fun pinnedPagesAreNeverEvictionCandidates() {
    assertNull(LeastRecentlyUsedPageEviction.selectCandidate(listOf(
      PageEvictionCandidate(0, 1, 12, 2),
      PageEvictionCandidate(1, 2, 13, 1))))
  }
}
