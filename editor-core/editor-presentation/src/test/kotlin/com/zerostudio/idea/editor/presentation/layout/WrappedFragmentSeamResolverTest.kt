package com.zerostudio.idea.editor.presentation.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WrappedFragmentSeamResolverTest {
  private val resolver = WrappedFragmentSeamResolver()

  @Test
  fun defersTheContextTailAndReturnsOnlyCompleteRowsOwnedByTheCore() {
    val rows = listOf(
      row(0, 1_000L, 1_010L),
      row(1, 1_010L, 1_020L),
      row(2, 1_020L, 1_030L),
      row(3, 1_030L, 1_040L),
    )

    val result = resolver.resolve(
      rows = rows,
      expectedStartUtf16 = 1_000L,
      coreEndUtf16 = 1_025L,
      contextEndUtf16 = 1_040L,
      logicalLineEndUtf16 = 2_000L,
    )

    assertEquals(listOf(1_000L, 1_010L, 1_020L), result.rows.map { it.startUtf16 })
    assertEquals(1_030L, result.nextStartUtf16)
  }

  @Test
  fun retainsFinalContextRowWhenTheLogicalLineActuallyEndsThere() {
    val rows = listOf(
      row(0, 5_000L, 5_012L),
      row(1, 5_012L, 5_020L),
    )

    val result = resolver.resolve(
      rows = rows,
      expectedStartUtf16 = 5_000L,
      coreEndUtf16 = 5_018L,
      contextEndUtf16 = 5_020L,
      logicalLineEndUtf16 = 5_020L,
    )

    assertEquals(2, result.rows.size)
    assertEquals(5_020L, result.nextStartUtf16)
  }

  @Test
  fun allowsAVisualRowToCrossTheCoreBoundaryWithoutSplittingIt() {
    val rows = listOf(
      row(0, 10_000L, 10_018L),
      row(1, 10_018L, 10_030L),
      row(2, 10_030L, 10_042L),
    )

    val result = resolver.resolve(
      rows = rows,
      expectedStartUtf16 = 10_000L,
      coreEndUtf16 = 10_025L,
      contextEndUtf16 = 10_042L,
      logicalLineEndUtf16 = 10_042L,
    )

    assertEquals(listOf(10_000L, 10_018L), result.rows.map { it.startUtf16 })
    assertEquals(10_030L, result.nextStartUtf16)
  }

  @Test
  fun rejectsAContextThatDoesNotStartAtTheUnconsumedVisualBoundary() {
    assertThrows(IllegalArgumentException::class.java) {
      resolver.resolve(
        rows = listOf(row(0, 100L, 110L)),
        expectedStartUtf16 = 105L,
        coreEndUtf16 = 108L,
        contextEndUtf16 = 110L,
        logicalLineEndUtf16 = 110L,
      )
    }
  }

  @Test
  fun rejectsDiscontinuousComposeRowRanges() {
    assertThrows(IllegalArgumentException::class.java) {
      resolver.resolve(
        rows = listOf(row(0, 0L, 10L), row(1, 11L, 20L)),
        expectedStartUtf16 = 0L,
        coreEndUtf16 = 15L,
        contextEndUtf16 = 20L,
        logicalLineEndUtf16 = 20L,
      )
    }
  }

  private fun row(index: Int, start: Long, end: Long) = WrappedVisualLine(
    index = index,
    startUtf16 = start,
    endUtf16 = end,
    leftPx = 0f,
    rightPx = 100f,
    topPx = index * 20f,
    bottomPx = (index + 1) * 20f,
    baselinePx = index * 20f + 15f,
  )
}
