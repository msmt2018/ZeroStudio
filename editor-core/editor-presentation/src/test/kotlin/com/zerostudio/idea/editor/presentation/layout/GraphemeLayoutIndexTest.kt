package com.zerostudio.idea.editor.presentation.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphemeLayoutIndexTest {
  @Test
  fun indexesCombiningSequenceAsOneCharacterBoundaryRange() {
    val index = GraphemeLayoutIndex(windowStartUtf16 = 9_000_000_000L, text = "e\u0301x")

    assertEquals(2, index.graphemeCount)
    assertEquals(
      listOf(9_000_000_000L, 9_000_000_002L, 9_000_000_003L),
      index.boundaryOffsets(),
    )
    assertFalse(index.isBoundary(9_000_000_001L))
    assertTrue(index.isBoundary(9_000_000_002L))
  }

  @Test
  fun surrogatePairIsNeverSplitByBoundaryNavigation() {
    val index = GraphemeLayoutIndex(windowStartUtf16 = 100L, text = "A\uD83D\uDE03B")

    assertEquals(listOf(100L, 101L, 103L, 104L), index.boundaryOffsets())
    assertEquals(101L, index.floorBoundary(102L))
    assertEquals(103L, index.ceilBoundary(102L))
    assertEquals(101L, index.previousBoundary(103L))
    assertEquals(103L, index.nextBoundary(101L))
  }

  @Test
  fun emptyWindowHasOneBoundaryAndNoGraphemes() {
    val index = GraphemeLayoutIndex(windowStartUtf16 = 42L, text = "")

    assertEquals(0, index.graphemeCount)
    assertEquals(listOf(42L), index.boundaryOffsets())
    assertTrue(index.isBoundary(42L))
  }

  @Test(expected = IllegalArgumentException::class)
  fun navigationRejectsOffsetsOutsideWindow() {
    GraphemeLayoutIndex(windowStartUtf16 = 10L, text = "abc").floorBoundary(9L)
  }

  @Test(expected = IllegalArgumentException::class)
  fun indexRejectsOversizedWindow() {
    GraphemeLayoutIndex(
      windowStartUtf16 = 0L,
      text = "x".repeat(GraphemeLayoutIndex.MAX_WINDOW_UTF16_UNITS + 1),
    )
  }
}
