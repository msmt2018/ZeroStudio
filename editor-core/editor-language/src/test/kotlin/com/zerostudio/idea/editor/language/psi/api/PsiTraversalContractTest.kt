package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.TraversalOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiTraversalContractTest {
  @Test
  fun traversalOptionsRejectInvalidLimits() {
    assertTrue(runCatching { PsiTraversalOptions(maxElements = 0) }.isFailure)
    assertTrue(runCatching { PsiTraversalOptions(maxDepth = 0) }.isFailure)
  }

  @Test
  fun traversalResultSeparatesVisitorStopFromLimit() {
    val stopped = PsiTraversalResult(3, true, false)
    val limited = PsiTraversalResult(5, false, true)
    assertEquals(3, stopped.visitedCount)
    assertTrue(stopped.stoppedByVisitor)
    assertFalse(stopped.limitReached)
    assertEquals(5, limited.visitedCount)
    assertFalse(limited.stoppedByVisitor)
    assertTrue(limited.limitReached)
  }

  @Test
  fun traversalOrderRemainsExplicit() {
    assertEquals(TraversalOrder.PRE_ORDER, PsiTraversalOptions().order)
  }
}
