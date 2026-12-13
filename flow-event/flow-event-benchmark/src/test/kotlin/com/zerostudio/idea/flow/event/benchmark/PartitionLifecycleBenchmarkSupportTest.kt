package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifies partition churn releases stream registrations and sequence state at registry scale. */
public class PartitionLifecycleBenchmarkSupportTest {
  @Test
  public fun repeatedPartitionLifecycleReturnsToSinglePartitionBaseline() {
    verifyLifecycleCycles(backgroundPartitions = 1, cycles = 128)
  }

  @Test
  public fun repeatedPartitionLifecycleReturnsToThirtyTwoPartitionBaseline() {
    verifyLifecycleCycles(backgroundPartitions = 32, cycles = 128)
  }

  @Test
  public fun repeatedPartitionLifecycleReturnsToMaximumBenchmarkPartitionBaseline() {
    verifyLifecycleCycles(backgroundPartitions = 128, cycles = 128)
  }

  private fun verifyLifecycleCycles(backgroundPartitions: Int, cycles: Int) {
    val support = PartitionLifecycleBenchmarkSupport(backgroundPartitions)
    support.setUp()
    try {
      repeat(cycles) {
        assertEquals(1, support.createPublishAndReleasePartition())
      }
    } finally {
      support.tearDown()
    }
  }
}
