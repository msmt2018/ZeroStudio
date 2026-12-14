package com.zerostudio.idea.flow.event.runtime.operation

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.runtime.internal.isOwnedBy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates an operation without owning its business implementation.
 *
 * The supplied worker Job remains the executor's work. The handle can request its cancellation,
 * while the executor reports queue, running, progress, pause, and terminal outcome explicitly.
 */
public class OperationHandle internal constructor(
  public val id: OperationId,
  private val worker: Job,
  private val onTerminal: (OperationHandle) -> Unit,
) {
  private val lifecycleLock = Any()
  private val terminalNotified = AtomicBoolean(false)
  private val mutableSnapshot = MutableStateFlow(
    OperationSnapshot(id = id, state = OperationState.CREATED),
  )

  public val snapshot: StateFlow<OperationSnapshot> = mutableSnapshot.asStateFlow()

  internal fun observeWorkerCompletion() {
    worker.invokeOnCompletion(::onWorkerCompleted)
  }

  public fun markQueued() {
    transition(OperationState.QUEUED, setOf(OperationState.CREATED))
  }

  public fun markRunning() {
    transition(
      OperationState.RUNNING,
      setOf(OperationState.CREATED, OperationState.QUEUED, OperationState.PAUSED),
    )
  }

  public fun markPaused() {
    transition(OperationState.PAUSED, setOf(OperationState.RUNNING))
  }

  public fun reportProgress(progress: ProgressSnapshot) {
    synchronized(lifecycleLock) {
      val current = mutableSnapshot.value
      check(current.state == OperationState.RUNNING) {
        "Progress can only be reported while an operation is running"
      }
      val previous = current.progress
      require(previous == null || progress.completedUnits >= previous.completedUnits) {
        "Operation progress cannot move backwards"
      }
      require(
        previous?.totalUnits == null ||
          previous.totalUnits == progress.totalUnits,
      ) {
        "Operation progress total cannot change once established"
      }
      mutableSnapshot.value = current.copy(progress = progress)
    }
  }

  /**
   * Requests cancellation of the executor's Job.
   *
   * The operation remains nonterminal until the worker finishes or the executor reports a
   * terminal outcome. A cancellation request is not proof that the work stopped.
   */
  public fun requestCancellation() {
    requestCancellationIfNeeded()
  }

  private fun requestCancellationIfNeeded(): Boolean {
    val shouldCancelWorker = synchronized(lifecycleLock) {
      val current = mutableSnapshot.value
      when {
        current.state == OperationState.CANCEL_REQUESTED -> false
        current.state in TERMINAL_STATES -> false
        current.state in CANCELLABLE_STATES -> {
          mutableSnapshot.value = current.copy(state = OperationState.CANCEL_REQUESTED)
          true
        }
        else -> error("Cannot request cancellation from ${current.state}")
      }
    }
    if (shouldCancelWorker) {
      worker.cancel(CancellationException("Operation '${id.value}' was cancelled"))
    }
    return shouldCancelWorker
  }

  public fun finish(outcome: OperationOutcome) {
    val terminalState = outcome.toState()
    synchronized(lifecycleLock) {
      val current = mutableSnapshot.value
      check(current.state in FINISHABLE_STATES) {
        "Cannot finish an operation from ${current.state}"
      }
      mutableSnapshot.value = current.copy(state = terminalState, outcome = outcome)
    }
    notifyTerminal()
  }

  public suspend fun cancelAndJoin() {
    val currentJob = currentCoroutineContext()[Job]
    check(!currentJob.isOwnedBy(worker)) {
      "An operation cannot synchronously join its own worker"
    }
    requestCancellationIfNeeded()
    worker.cancelAndJoin()
    if (mutableSnapshot.value.state !in TERMINAL_STATES) {
      finish(OperationOutcome.Cancelled)
    }
  }

  private fun transition(target: OperationState, allowedFrom: Set<OperationState>) {
    synchronized(lifecycleLock) {
      val current = mutableSnapshot.value
      check(current.state in allowedFrom) {
        "Cannot transition an operation from ${current.state} to $target"
      }
      mutableSnapshot.value = current.copy(state = target)
    }
  }

  private fun onWorkerCompleted(cause: Throwable?) {
    synchronized(lifecycleLock) {
      val current = mutableSnapshot.value
      if (current.state in TERMINAL_STATES) return
      val outcome = if (
        cause is CancellationException || current.state == OperationState.CANCEL_REQUESTED
      ) {
        OperationOutcome.Cancelled
      } else {
        OperationOutcome.Failed(FailureCode.INTERNAL)
      }
      mutableSnapshot.value = current.copy(state = outcome.toState(), outcome = outcome)
    }
    notifyTerminal()
  }

  private fun notifyTerminal() {
    if (terminalNotified.compareAndSet(false, true)) onTerminal(this)
  }

  private fun OperationOutcome.toState(): OperationState = when (this) {
    OperationOutcome.Completed -> OperationState.COMPLETED
    is OperationOutcome.Failed -> OperationState.FAILED
    OperationOutcome.Cancelled -> OperationState.CANCELLED
    is OperationOutcome.Partial -> OperationState.PARTIAL
  }

  private companion object {
    val CANCELLABLE_STATES = setOf(
      OperationState.CREATED,
      OperationState.QUEUED,
      OperationState.RUNNING,
      OperationState.PAUSED,
    )
    val FINISHABLE_STATES = CANCELLABLE_STATES + OperationState.CANCEL_REQUESTED
    val TERMINAL_STATES = setOf(
      OperationState.CANCELLED,
      OperationState.COMPLETED,
      OperationState.FAILED,
      OperationState.PARTIAL,
    )
  }
}
