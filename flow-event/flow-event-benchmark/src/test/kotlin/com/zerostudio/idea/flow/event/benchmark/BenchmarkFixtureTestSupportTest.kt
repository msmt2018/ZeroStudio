package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Verifies exception precedence and cleanup guarantees of the shared fixture harness. */
public class BenchmarkFixtureTestSupportTest {
  @Test
  public fun setupFailureStillRunsTeardownAndPreservesSetupException() {
    val setupFailure = IllegalStateException("setup failed")
    var teardownCalled = false

    val actual = captureFailure {
      withBenchmarkFixture(
        setup = { throw setupFailure },
        teardown = { teardownCalled = true },
        operation = { error("operation must not run after setup failure") },
      )
    }

    assertSame(setupFailure, actual)
    assertTrue(teardownCalled)
    assertEquals(0, actual.suppressed.size)
  }

  @Test
  public fun operationFailureRemainsPrimaryWhenTeardownAlsoFails() {
    val operationFailure = IllegalArgumentException("operation failed")
    val teardownFailure = IllegalStateException("teardown failed")

    val actual = captureFailure {
      withBenchmarkFixture(
        setup = {},
        teardown = { throw teardownFailure },
        operation = { throw operationFailure },
      )
    }

    assertSame(operationFailure, actual)
    assertEquals(1, actual.suppressed.size)
    assertSame(teardownFailure, actual.suppressed.single())
  }

  @Test
  public fun teardownFailureIsPropagatedWhenOperationSucceeds() {
    val teardownFailure = IllegalStateException("teardown failed")

    val actual = captureFailure {
      withBenchmarkFixture(
        setup = {},
        teardown = { throw teardownFailure },
        operation = { "completed" },
      )
    }

    assertSame(teardownFailure, actual)
  }

  @Test
  public fun identicalOperationAndTeardownFailureIsNotSelfSuppressed() {
    val sharedFailure = IllegalStateException("shared failure")

    val actual = captureFailure {
      withBenchmarkFixture(
        setup = {},
        teardown = { throw sharedFailure },
        operation = { throw sharedFailure },
      )
    }

    assertSame(sharedFailure, actual)
    assertEquals(0, actual.suppressed.size)
  }

  private fun captureFailure(block: () -> Unit): Throwable {
    try {
      block()
    } catch (failure: Throwable) {
      return failure
    }
    throw AssertionError("Expected fixture execution to fail")
  }
}
