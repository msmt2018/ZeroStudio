package com.zerostudio.idea.editor.document.io.recovery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryDurabilityStateTest {
  @Test fun reportsUndurableAndDegradedState() {
    val state = RecoveryDurabilityState(
      acceptedSequence = 12L,
      durableSequence = 9L,
      queueDepth = 3,
      degraded = true,
      lastFailureCategory = "QueueSaturated",
    )
    assertTrue(state.hasUndurableWork)
    assertTrue(state.degraded)
  }

  @Test fun emptyStateIsHealthy() {
    assertFalse(RecoveryDurabilityState.EMPTY.hasUndurableWork)
    assertFalse(RecoveryDurabilityState.EMPTY.degraded)
  }
}