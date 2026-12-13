package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageCacheBudgetTest {
  @Test fun admitsOnlyWhenTotalFitsWithoutOverflowingAddition() {
    val budget = PageCacheBudget(100)
    assertTrue(budget.admits(60, 40))
    assertFalse(budget.admits(61, 40))
    assertFalse(budget.admits(0, 101))
    assertFalse(PageCacheBudget(Long.MAX_VALUE).admits(Long.MAX_VALUE - 1, 2))
  }

  @Test fun rejectsNegativeAccountingInputs() {
    val budget = PageCacheBudget(10)
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { budget.admits(-1, 0) }
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) { budget.admits(0, -1) }
  }
}
