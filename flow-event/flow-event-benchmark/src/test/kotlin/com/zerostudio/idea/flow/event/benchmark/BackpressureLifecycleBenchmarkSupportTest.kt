package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Verifies that the JMH fixture establishes and tears down real backpressure states. */
public class BackpressureLifecycleBenchmarkSupportTest {
  @Test
  public fun releasingSlowConsumerResumesPublisherAndDrainsAllReceipts() {
    val support = BackpressureLifecycleBenchmarkSupport()
    support.setUp()
    try {
      assertEquals(1, support.releaseBackpressure())
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun closingSaturatedBusUnblocksPublisherWithClosedResult() {
    val support = BackpressureLifecycleBenchmarkSupport()
    support.setUp()
    try {
      assertEquals(1, support.closeWhileBackpressured())
    } finally {
      support.tearDown()
    }
  }

  @Test
  public fun callerCancellationTerminatesSuspendedPublisherAndEmitter() {
    val support = BackpressureLifecycleBenchmarkSupport()
    support.setUp()
    try {
      assertEquals(1, support.cancelPublisherWhileBackpressured())
    } finally {
      support.tearDown()
    }
  }
}
