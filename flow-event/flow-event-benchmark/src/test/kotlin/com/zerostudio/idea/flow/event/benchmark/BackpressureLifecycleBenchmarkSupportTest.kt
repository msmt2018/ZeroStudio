package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifies rendezvous backpressure, shutdown, cancellation and complete fixture teardown. */
public class BackpressureLifecycleBenchmarkSupportTest {
  @Test
  public fun releasingSlowConsumerResumesPublisherAndDrainsAllReceipts() {
    val support = BackpressureLifecycleBenchmarkSupport()
    try {
      support.setUp()
      assertEquals(1, support.releaseBackpressure())
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun closingSaturatedBusUnblocksPublisherWithClosedResult() {
    val support = BackpressureLifecycleBenchmarkSupport()
    try {
      support.setUp()
      assertEquals(1, support.closeWhileBackpressured())
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun callerCancellationTerminatesSuspendedPublisherAndEmitter() {
    val support = BackpressureLifecycleBenchmarkSupport()
    try {
      support.setUp()
      assertEquals(1, support.cancelPublisherWhileBackpressured())
    } finally {
      support.tearDown()
    }
  }
}
