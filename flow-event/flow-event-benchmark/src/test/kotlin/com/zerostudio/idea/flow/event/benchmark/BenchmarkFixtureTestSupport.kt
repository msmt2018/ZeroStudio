package com.zerostudio.idea.flow.event.benchmark

/**
 * Runs a benchmark fixture while preserving the primary setup/operation failure if cleanup also
 * fails. A teardown exception is suppressed onto the original failure instead of masking it.
 */
internal inline fun <T> withBenchmarkFixture(
  setup: () -> Unit,
  teardown: () -> Unit,
  operation: () -> T,
): T {
  var primaryFailure: Throwable? = null
  try {
    setup()
    return operation()
  } catch (failure: Throwable) {
    primaryFailure = failure
    throw failure
  } finally {
    try {
      teardown()
    } catch (cleanupFailure: Throwable) {
      val original = primaryFailure
      if (original == null) {
        throw cleanupFailure
      }
      if (cleanupFailure !== original) {
        original.addSuppressed(cleanupFailure)
      }
    }
  }
}
