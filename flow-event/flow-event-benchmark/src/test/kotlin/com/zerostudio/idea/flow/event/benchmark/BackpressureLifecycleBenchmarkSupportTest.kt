package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifies rendezvous backpressure, shutdown, cancellation and complete fixture teardown. */
public class BackpressureLifecycleBenchmarkSupportTest {
  @Test
  public fun releasingSlowConsumerResumesPublisherAndDrainsAllReceipts() {
    val support = BackpressureLifecycleBenchmarkSupport()
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.verifyBackpressureActive()
      assertEquals(1, support.releaseBackpressure())
    }
  }

  @Test
  public fun closingSaturatedBusUnblocksPublisherWithClosedResult() {
    val support = BackpressureLifecycleBenchmarkSupport()
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.verifyBackpressureActive()
      assertEquals(1, support.closeWhileBackpressured())
    }
  }

  @Test
  public fun teardownRemainsIdempotentAfterLifecycleOperationCompletes() {
    val support = BackpressureLifecycleBenchmarkSupport()
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.verifyBackpressureActive()
      assertEquals(1, support.cancelPublisherWhileBackpressured())
      support.tearDown()
    }
  }

  @Test
  public fun callerCancellationTerminatesSuspendedPublisherAndEmitter() {
    val support = BackpressureLifecycleBenchmarkSupport()
    withBenchmarkFixture(support::setUp, support::tearDown) {
      support.verifyBackpressureActive()
      assertEquals(1, support.cancelPublisherWhileBackpressured())
    }
  }
}
