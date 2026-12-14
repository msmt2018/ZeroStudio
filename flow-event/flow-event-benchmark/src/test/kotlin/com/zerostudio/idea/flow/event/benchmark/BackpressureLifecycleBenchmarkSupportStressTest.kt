package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Repeats lifecycle transitions to detect leaked leases and order-dependent fixture state. */
public class BackpressureLifecycleBenchmarkSupportStressTest {
  @Test
  public fun repeatedCollectorStartupAndTeardownLeavesNoActivePublisherLease() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      withBenchmarkFixture(support::setUp, support::tearDown) {
        support.verifyBackpressureActive()
      }
    }
  }

  @Test
  public fun repeatedCancellationCyclesReturnEveryPublisherLeaseToZero() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      withBenchmarkFixture(support::setUp, support::tearDown) {
        support.verifyBackpressureActive()
        assertEquals(1, support.cancelPublisherWhileBackpressured())
      }
    }
  }

  @Test
  public fun repeatedCloseCyclesReturnEveryPublisherLeaseToZero() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      withBenchmarkFixture(support::setUp, support::tearDown) {
        support.verifyBackpressureActive()
        assertEquals(1, support.closeWhileBackpressured())
      }
    }
  }

  @Test
  public fun repeatedReleaseCyclesDrainBothRendezvousStagesExactlyOnce() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      withBenchmarkFixture(support::setUp, support::tearDown) {
        support.verifyBackpressureActive()
        assertEquals(1, support.releaseBackpressure())
      }
    }
  }

  private companion object {
    const val CYCLE_COUNT = 12
  }
}
