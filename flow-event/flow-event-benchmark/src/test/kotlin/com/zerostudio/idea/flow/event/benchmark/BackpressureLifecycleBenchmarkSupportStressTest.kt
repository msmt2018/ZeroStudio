package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Repeats lifecycle transitions to detect leaked leases and order-dependent fixture state. */
public class BackpressureLifecycleBenchmarkSupportStressTest {
  @Test
  public fun repeatedCancellationCyclesReturnEveryPublisherLeaseToZero() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      try {
        support.setUp()
        assertEquals(1, support.cancelPublisherWhileBackpressured())
      } finally {
        support.tearDown()
      }
    }
  }

  @Test
  public fun repeatedCloseCyclesReturnEveryPublisherLeaseToZero() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      try {
        support.setUp()
        assertEquals(1, support.closeWhileBackpressured())
      } finally {
        support.tearDown()
      }
    }
  }

  @Test
  public fun repeatedReleaseCyclesDrainBothRendezvousStagesExactlyOnce() {
    repeat(CYCLE_COUNT) {
      val support = BackpressureLifecycleBenchmarkSupport()
      try {
        support.setUp()
        assertEquals(1, support.releaseBackpressure())
      } finally {
        support.tearDown()
      }
    }
  }

  private companion object {
    const val CYCLE_COUNT = 12
  }
}
