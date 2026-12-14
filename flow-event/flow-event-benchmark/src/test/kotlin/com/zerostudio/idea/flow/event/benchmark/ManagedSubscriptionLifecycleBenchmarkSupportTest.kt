package com.zerostudio.idea.flow.event.benchmark

import org.junit.Test

class ManagedSubscriptionLifecycleBenchmarkSupportTest {
  @Test
  fun repeatedSubscriptionLifecycleReturnsToStableCollectorBaseline() {
    for (stableCollectorCount in listOf(1, 8, 32, 128)) {
      val support = ManagedSubscriptionLifecycleBenchmarkSupport(stableCollectorCount)
      try {
        support.start()
        repeat(LIFECYCLE_ITERATIONS) {
          support.subscribeAndCancel()
        }
      } finally {
        support.close()
      }
    }
  }

  @Test
  fun teardownIsIdempotent() {
    val support = ManagedSubscriptionLifecycleBenchmarkSupport(stableCollectorCount = 8)
    support.start()

    support.close()
    support.close()
  }

  private companion object {
    const val LIFECYCLE_ITERATIONS = 64
  }
}
