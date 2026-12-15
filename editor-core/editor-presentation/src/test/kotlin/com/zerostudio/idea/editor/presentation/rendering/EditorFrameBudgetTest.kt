package com.zerostudio.idea.editor.presentation.rendering

import org.junit.Assert.*
import org.junit.Test

class EditorFrameBudgetTest {
  @Test fun firstWorkAlwaysRunsAndLaterWorkDefersAtZeroBudget() {
    var now = 10L
    val budget = EditorFrameBudget(0f) { now }
    var first = false
    var second = false
    assertTrue(budget.tryRun { first = true; now += 1_000_000L })
    assertTrue(first)
    assertTrue(budget.isSpent)
    assertFalse(budget.tryRun { second = true })
    assertFalse(second)
    assertTrue(budget.hasDeferred)
  }

  @Test fun measuredTimeConsumesBudgetAndResetStartsANewFrame() {
    var now = 0L
    val budget = EditorFrameBudget(2f) { now }
    budget.measure { now += 1_500_000L }
    assertFalse(budget.isSpent)
    budget.measure { now += 600_000L }
    assertTrue(budget.isSpent)
    budget.reset()
    assertFalse(budget.isSpent)
    assertFalse(budget.hasDeferred)
    assertTrue(budget.tryRun {})
  }

  @Test fun deferredWorkSchedulesNonDirtyContinuationFrame() {
    val requests = ArrayList<Long>()
    val scheduler = EditorDrawScheduler(requestFrame = requests::add)
    val budget = EditorFrameBudget(0f)
    assertFalse(budget.scheduleDeferredFrame(scheduler))
    budget.defer()
    assertTrue(budget.scheduleDeferredFrame(scheduler))
    assertFalse(budget.hasDeferred)
    assertEquals(1, requests.size)
    val invalidation = checkNotNull(scheduler.consumePendingInvalidation())
    assertFalse(invalidation.fullFrame)
    assertTrue(invalidation.dirtyRectangles.isEmpty())
  }

  @Test fun continuationCoalescesWithAlreadyPendingFrame() {
    val requests = ArrayList<Long>()
    val scheduler = EditorDrawScheduler(requestFrame = requests::add)
    scheduler.invalidate()
    val first = requests.single()
    scheduler.requestDeferredFrame()
    assertEquals(1, requests.size)
    val pending = checkNotNull(scheduler.consumePendingInvalidation())
    assertTrue(pending.fullFrame)
    assertTrue(pending.generation > first)
  }

  @Test fun elapsedTimeSaturatesAndInvalidInputsAreRejected() {
    val budget = EditorFrameBudget(Float.MAX_VALUE)
    budget.spend(Long.MAX_VALUE)
    budget.spend(1L)
    assertTrue(budget.isSpent)
    assertThrows(IllegalArgumentException::class.java) { budget.budgetMillis = Float.NaN }
    assertThrows(IllegalArgumentException::class.java) { budget.spend(-1L) }
  }
}
