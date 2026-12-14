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
      withBenchmarkFixture(support::setUp, support::tearDown) {
        support.prepareTargetScope()
        support.verifyTargetScopePrepared()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      }
    }
  }

  @Test
  public fun invocationProtocolRejectsDuplicatePreparationAndRelease() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 1,
      targetSequenceKeyCount = 1,
    )
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.prepareTargetScope()
      support.verifyTargetScopePrepared()
      assertThrows(IllegalStateException::class.java) {
        support.prepareTargetScope()
      }
      support.releaseTargetScope()
      assertThrows(IllegalStateException::class.java) {
        support.releaseTargetScope()
      }
      support.verifyTargetScopeReleased()
    }
  }

  @Test
  public fun repeatedTargetReclamationDoesNotAccumulateOwnerKeys() {
    val support = ScopeReleaseBenchmarkSupport(
      backgroundScopeCount = 8,
      targetSequenceKeyCount = 4,
    )
    withBenchmarkFixture(support::setUp, support::tearDown) {
      repeat(16) {
        support.prepareTargetScope()
        support.verifyTargetScopePrepared()
        assertEquals(1, support.releaseTargetScope())
        support.verifyTargetScopeReleased()
      }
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
