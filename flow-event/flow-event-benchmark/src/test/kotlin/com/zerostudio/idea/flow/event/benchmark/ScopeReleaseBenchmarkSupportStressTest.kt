package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Exercises the largest supported owner topology and repeated target-owner reclamation.
 *
 * Preparation must retain every target topic key before release; the measured operation must
 * remove only the target owner's keys and preserve all unrelated owners.
 */
public class ScopeReleaseBenchmarkSupportStressTest {
  @Test
  public fun maximumBackgroundTopologyPreservesEveryUnrelatedOwner() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = MAX_BACKGROUND_SCOPES,
      targetSequenceKeyCount = MAX_TARGET_KEYS,
    )
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.prepareTargetScope()
      support.verifyTargetScopePrepared()
      assertEquals(1, support.releaseTargetScope())
      support.verifyTargetScopeReleased()
    }
  }

  @Test
  public fun repeatedInvocationScopesAreFullyReclaimed() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 32,
      targetSequenceKeyCount = 16,
    )
    withBenchmarkFixture(support::setUp, support::tearDown) {
      repeat(RECLAMATION_CYCLES) {
        support.prepareTargetScope()
        support.verifyTargetScopePrepared()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      }
    }
  }

  private companion object {
    const val MAX_BACKGROUND_SCOPES = 128
    const val MAX_TARGET_KEYS = 16
    const val RECLAMATION_CYCLES = 24
  }
}
