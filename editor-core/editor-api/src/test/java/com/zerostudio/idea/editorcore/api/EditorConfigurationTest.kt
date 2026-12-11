package com.zerostudio.idea.editorcore.api

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class EditorConfigurationTest {
  @Test
  fun engineConfigurationRejectsInvalidPageBudgets() {
    assertFailsWith<IllegalArgumentException> {
      EditorEngineConfiguration(
        maxResidentPageBytes = 128L * 1024L,
        preferredPageBytes = 256 * 1024,
      )
    }
  }

  @Test
  fun sessionOptionsCannotExceedEngineBudgets() {
    val engine = EditorEngineConfiguration(
      maxUndoHistoryBytes = 8L * 1024L * 1024L,
      maxTransactionReplacementUtf16Units = 256L * 1024L,
    )

    EditorSessionOptions(
      maxUndoHistoryBytes = 4L * 1024L * 1024L,
      maxTransactionReplacementUtf16Units = 128L * 1024L,
    ).validateAgainst(engine)

    assertFailsWith<IllegalArgumentException> {
      EditorSessionOptions(maxUndoHistoryBytes = 16L * 1024L * 1024L)
        .validateAgainst(engine)
    }
    assertFailsWith<IllegalArgumentException> {
      EditorSessionOptions(maxTransactionReplacementUtf16Units = 512L * 1024L)
        .validateAgainst(engine)
    }
  }

  @Test
  fun disablingUndoAllowsZeroHistoryBudget() {
    EditorSessionOptions(
      enableUndoRedo = false,
      maxUndoHistoryBytes = 0L,
    ).validateAgainst(EditorEngineConfiguration(maxUndoHistoryBytes = 0L))
  }

  @Test
  fun lifecycleEnforcesTerminalCloseAndLegalSaveTransitions() {
    assertTrue(EditorSessionLifecycle.READY.canTransitionTo(EditorSessionLifecycle.SAVING))
    assertTrue(EditorSessionLifecycle.SAVING.canTransitionTo(EditorSessionLifecycle.READY))
    assertTrue(EditorSessionLifecycle.FAILED.canTransitionTo(EditorSessionLifecycle.LOADING))
    assertTrue(EditorSessionLifecycle.CLOSING.canTransitionTo(EditorSessionLifecycle.CLOSED))
    assertFalse(EditorSessionLifecycle.CLOSED.canTransitionTo(EditorSessionLifecycle.READY))
    assertFalse(EditorSessionLifecycle.CREATED.canTransitionTo(EditorSessionLifecycle.SAVING))
  }
}
