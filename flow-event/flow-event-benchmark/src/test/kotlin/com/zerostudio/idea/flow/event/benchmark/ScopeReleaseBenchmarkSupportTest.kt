package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** Validates the benchmark fixture lifecycle independently from JMH runner integration. */
public class ScopeReleaseBenchmarkSupportTest {
  @Test
  public fun targetScopeReclamationPreservesUnrelatedOwnersAcrossRepresentativeTopologySizes() {
    val cases = listOf(
      1 to 1,
      8 to 4,
      32 to 16,
    )

    cases.forEach { (backgroundScopes, targetKeys) ->
      val support = ScopeReleaseBenchmarkSupport(backgroundScopes, targetKeys)
      support.setUp()
      try {
        support.prepareTargetScope()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      } finally {
        support.tearDown()
      }
    }
  }

  @Test
  public fun invocationProtocolRejectsDuplicatePreparationAndRelease() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 1,
      targetSequenceKeyCount = 1,
    )
    support.setUp()
    try {
      support.prepareTargetScope()
      assertThrows(IllegalStateException::class.java) {
        support.prepareTargetScope()
      }
      support.releaseTargetScope()
      assertThrows(IllegalStateException::class.java) {
        support.releaseTargetScope()
      }
      support.verifyTargetScopeReleased()
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun repeatedTargetReclamationDoesNotAccumulateOwnerKeys() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 8,
      targetSequenceKeyCount = 4,
    )
    support.setUp()
    try {
      repeat(16) {
        support.prepareTargetScope()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      }
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun fixtureRejectsUnsupportedTopologyBeforeAllocatingBus() {
    assertThrows(IllegalArgumentException::class.java) {
      ScopeReleaseBenchmarkSupport(
        backgroundScopeCount = 0,
        targetSequenceKeyCount = 1,
      ).setUp()
    }
    assertThrows(IllegalArgumentException::class.java) {
      ScopeReleaseBenchmarkSupport(
        backgroundScopeCount = 1,
        targetSequenceKeyCount = 17,
      ).setUp()
    }
  }
}
