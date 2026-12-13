package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Exercises the largest supported owner topology and repeated target-owner reclamation.
 *
 * The fixture must not begin a new release while a prior one-shot collector or publisher still
 * owns the scope. These tests deliberately use the same production fixture used by JMH.
 */
public class ScopeReleaseBenchmarkSupportStressTest {
  @Test
  public fun maximumBackgroundTopologyPreservesEveryUnrelatedOwner() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = MAX_BACKGROUND_SCOPES,
      targetSequenceKeyCount = MAX_TARGET_KEYS,
    )
    support.setUp()
    try {
      support.prepareTargetScope()
      assertEquals(1, support.releaseTargetScope())
      support.verifyTargetScopeReleased()
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun repeatedInvocationScopesAreFullyReclaimed() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 32,
      targetSequenceKeyCount = 16,
    )
    support.setUp()
    try {
      repeat(RECLAMATION_CYCLES) {
        support.prepareTargetScope()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      }
    } finally {
      support.tearDown()
    }
  }

  private companion object {
    const val MAX_BACKGROUND_SCOPES = 128
    const val MAX_TARGET_KEYS = 16
    const val RECLAMATION_CYCLES = 24
  }
}
