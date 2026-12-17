package com.zerostudio.idea.flow.event.runtime.startup

import com.zerostudio.idea.flow.event.runtime.internal.requireRuntimeIdentifier
import com.zerostudio.idea.flow.event.runtime.monitoring.immutableSnapshotList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Executes a deterministic startup sequence and compensates completed steps in reverse order.
 *
 * A transaction is deliberately one-shot. Step IDs are validated before the first side effect.
 * A successful step must return the compensation for resources it acquired; a failed step must
 * clean up any resources it acquired before throwing because no compensation has been returned.
 *
 * Rollback always attempts every registered compensation. Non-cancellation failures are
 * aggregated in [RuntimeStartupException]. Caller cancellation is rethrown unchanged after
 * cleanup, with rollback failures attached as suppressed exceptions.
 */
public class RuntimeStartupTransaction {
  private val stateRef = AtomicReference(RuntimeStartupState.NEW)

  public val state: RuntimeStartupState
    get() = stateRef.get()

  /**
   * Runs [steps] in declaration order.
   *
   * This method may be invoked exactly once. Invalid step topology is rejected before changing
   * state or invoking any startup action.
   */
  public suspend fun start(steps: List<RuntimeStartupStep>) {
    val startupSteps = steps.toList()
    validateSteps(startupSteps)
    check(stateRef.compareAndSet(RuntimeStartupState.NEW, RuntimeStartupState.STARTING)) {
      "Startup transaction is one-shot and is currently ${stateRef.get()}"
    }

    val completed = ArrayList<Pair<String, RuntimeStartupCompensation>>(startupSteps.size)
    var activeStepId = "<none>"

    try {
      for (step in startupSteps) {
        activeStepId = step.id
        val compensation = step.start()
        completed += step.id to compensation
      }
      // A long-lived resource may terminate after signaling readiness but before the full
      // startup sequence commits. Verify every acquired resource before exposing STARTED.
      for ((stepId, compensation) in completed) {
        activeStepId = stepId
        compensation.verify()
      }
      currentCoroutineContext().ensureActive()
      stateRef.set(RuntimeStartupState.STARTED)
    } catch (startupCause: Throwable) {
      stateRef.set(RuntimeStartupState.ROLLING_BACK)
      val rollbackFailures = rollback(completed)

      when {
        startupCause is CancellationException && rollbackFailures.isEmpty() ->
          stateRef.set(RuntimeStartupState.CANCELLED)
        rollbackFailures.isEmpty() ->
          stateRef.set(RuntimeStartupState.ROLLED_BACK)
        else ->
          stateRef.set(RuntimeStartupState.ROLLBACK_FAILED)
      }

      if (startupCause is CancellationException || startupCause is Error) {
        rollbackFailures.forEach { failure ->
          if (failure.cause !== startupCause) startupCause.addSuppressed(failure.cause)
        }
        throw startupCause
      }

      throw RuntimeStartupException(
        failedStepId = activeStepId,
        startupCause = startupCause,
        rollbackFailures = rollbackFailures,
      )
    }
  }

  private fun validateSteps(steps: List<RuntimeStartupStep>) {
    val ids = HashSet<String>(steps.size)
    for (step in steps) {
      requireRuntimeIdentifier(step.id, "Startup step id")
      require(ids.add(step.id)) { "Duplicate startup step id '${step.id}'" }
    }
  }

  private suspend fun rollback(
    completed: List<Pair<String, RuntimeStartupCompensation>>,
  ): List<RuntimeStartupRollbackFailure> {
    val failures = ArrayList<RuntimeStartupRollbackFailure>()
    withContext(NonCancellable) {
      for ((stepId, compensation) in completed.asReversed()) {
        try {
          compensation.rollback()
        } catch (cause: Throwable) {
          failures += RuntimeStartupRollbackFailure(stepId, cause)
        }
      }
    }
    return immutableSnapshotList(failures)
  }
}
