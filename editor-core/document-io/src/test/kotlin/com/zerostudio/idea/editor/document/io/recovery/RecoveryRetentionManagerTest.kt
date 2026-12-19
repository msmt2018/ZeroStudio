package com.zerostudio.idea.editor.document.io.recovery

import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryRetentionManagerTest {
  @Test fun keepsActiveAndCheckpointedSessions() {
    val manager = RecoveryRetentionManager(RecoveryRetentionPolicy(maximumSessions = 1, maximumAgeMillis = 1))
    val sessions = listOf(
      RecoverySessionUsage("active", 10, 1, true, false),
      RecoverySessionUsage("checkpoint", 10, 1, false, true),
      RecoverySessionUsage("old", 10, 1, false, false),
    )
    assertEquals(listOf("old"), manager.selectForRemoval(sessions, nowMillis = 100))
  }
}