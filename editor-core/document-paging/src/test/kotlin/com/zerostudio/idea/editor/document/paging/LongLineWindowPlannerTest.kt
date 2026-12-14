package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LongLineWindowPlannerTest {
  @Test fun plansWholeLineWhenWithinWindowBudget() {
    val planner = LongLineWindowPlanner(128L)
    val result = planner.plan(40L, 90L, 75L)
    assertEquals(40L, result.windowStartByteOffset)
    assertEquals(130L, result.windowEndByteOffset)
    assertEquals(90L, result.byteLength)
    assertTrue(result.isWholeLine)
  }

  @Test fun centersBoundedWindowAroundTargetAndClampsAtLineEnd() {
    val planner = LongLineWindowPlanner(100L)
    val result = planner.plan(10L, 1_000L, 510L)
    assertEquals(460L, result.windowStartByteOffset)
    assertEquals(560L, result.windowEndByteOffset)
    assertEquals(100L, result.byteLength)
    assertFalse(result.isWholeLine)

    val atEnd = planner.plan(10L, 1_000L, 1_010L)
    assertEquals(910L, atEnd.windowStartByteOffset)
    assertEquals(1_010L, atEnd.windowEndByteOffset)
  }

  @Test fun supportsLongOffsetsWithoutIntNarrowing() {
    val start = Int.MAX_VALUE.toLong() + 17L
    val planner = LongLineWindowPlanner(64L)
    val result = planner.plan(start, 1_000L, start + 700L)
    assertEquals(start + 668L, result.windowStartByteOffset)
    assertEquals(start + 732L, result.windowEndByteOffset)
  }

  @Test fun emptyLineProducesEmptyWindowAtCaretOffset() {
    val result = LongLineWindowPlanner(16L).plan(123L, 0L, 123L)
    assertEquals(0L, result.byteLength)
    assertTrue(result.isWholeLine)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsTargetOutsideLogicalLine() {
    LongLineWindowPlanner(10L).plan(100L, 20L, 121L)
  }

  @Test(expected = ArithmeticException::class)
  fun rejectsOverflowingLineExtent() {
    LongLineWindowPlanner(10L).plan(Long.MAX_VALUE - 2L, 8L, Long.MAX_VALUE)
  }
}
