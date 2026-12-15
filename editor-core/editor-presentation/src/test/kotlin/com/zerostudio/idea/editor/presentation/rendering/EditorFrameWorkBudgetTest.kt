package com.zerostudio.idea.editor.presentation.rendering

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorFrameWorkBudgetTest {
  @Test
  fun firstDeferrableOperationAlwaysRunsAndLaterWorkDefersAfterBudget() {
    var now = 0L
    val budget = EditorFrameWorkBudget(budgetNanos = 10L, nanoTime = { now })

    budget.beginFrame()
    val first = budget.runDeferred {
      now += 4L
      "visible-row"
    }
    assertEquals("visible-row", first)

    now += 7L
    assertEquals(0L, budget.remainingNanos)
    assertNull(budget.runDeferred { "expensive-restyle" })
    assertTrue(budget.finishFrame())
  }

  @Test
  fun requiredWorkAlwaysRunsAndCountsAgainstDeferredBudget() {
    var now = 0L
    val budget = EditorFrameWorkBudget(budgetNanos = 5L, nanoTime = { now })

    budget.beginFrame()
    budget.runRequired { now += 9L }
    var optionalRan = false
    assertNull(budget.runDeferred { optionalRan = true })
    assertFalse(optionalRan)
    assertTrue(budget.finishFrame())
  }

  @Test
  fun newFrameResetsDeferredStateAndAllowsProgressAgain() {
    var now = 0L
    val budget = EditorFrameWorkBudget(budgetNanos = 3L, nanoTime = { now })

    budget.beginFrame()
    budget.runDeferred { now += 4L }
    assertNull(budget.runDeferred { "deferred" })
    assertTrue(budget.finishFrame())

    budget.beginFrame()
    assertEquals("next-frame-work", budget.runDeferred { "next-frame-work" })
    assertFalse(budget.finishFrame())
  }

  @Test
  fun failedOperationStillConsumesFrameWorkSlot() {
    var now = 0L
    val budget = EditorFrameWorkBudget(budgetNanos = 0L, nanoTime = { now })

    budget.beginFrame()
    try {
      budget.runDeferred<Unit> { error("renderer task failed") }
    } catch (_: IllegalStateException) {
      // The caller owns error reporting; the budget still accounts for attempted work.
    }
    assertNull(budget.runDeferred { "must-wait" })
    assertTrue(budget.finishFrame())
  }
}
