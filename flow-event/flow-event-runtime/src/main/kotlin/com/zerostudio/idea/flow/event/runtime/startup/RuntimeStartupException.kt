package com.zerostudio.idea.flow.event.runtime.startup

/** Failure produced when a startup step fails and rollback is attempted. */
public class RuntimeStartupException(
  public val failedStepId: String,
  startupCause: Throwable,
  rollbackFailures: List<RuntimeStartupRollbackFailure>,
) : Exception(
  "Runtime startup failed at step '$failedStepId'; " +
    if (rollbackFailures.isEmpty()) "all completed steps were rolled back"
    else "${rollbackFailures.size} rollback action(s) failed",
  startupCause,
) {
  /** Immutable snapshot of every rollback failure, in rollback execution order. */
  public val rollbackFailures: List<RuntimeStartupRollbackFailure> =
    rollbackFailures.toList().also { failures ->
      failures.forEach { failure ->
        if (failure.cause !== startupCause) addSuppressed(failure.cause)
      }
    }
}

/** Identifies a failed compensation without losing the original startup failure. */
public data class RuntimeStartupRollbackFailure(
  public val stepId: String,
  public val cause: Throwable,
)
