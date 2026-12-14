package com.zerostudio.idea.flow.event.runtime.request

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * One caller-owned request/response exchange.
 *
 * A transport completes or fails the handle when a response arrives. Cancellation and timeout
 * invoke the supplied transport cancellation callback exactly once. This class does not retry,
 * persist, or guarantee delivery across process boundaries. The cancellation callback must
 * initiate cancellation promptly without blocking; callback failures are propagated after the
 * request is finalized as an internal failure.
 */
public class PendingRequest<T : Any> internal constructor(
  public val id: RequestId,
  internal val deadlineNanos: Long,
  private val cancelTransport: () -> Unit,
  private val onTerminal: (PendingRequest<*>) -> Unit,
) {
  private val lock = Any()
  private val result = CompletableDeferred<RequestResult<T>>()
  private val mutableSnapshot = MutableStateFlow(RequestSnapshot(id, RequestState.PENDING))
  private val timeoutJob = AtomicReference<Job?>(null)

  public val snapshot: StateFlow<RequestSnapshot> = mutableSnapshot.asStateFlow()

  public suspend fun await(): RequestResult<T> {
    try {
      return result.await()
    } catch (cancelled: CancellationException) {
      withContext(NonCancellable) {
        try {
          cancel()
        } catch (failure: Throwable) {
          if (failure !== cancelled) cancelled.addSuppressed(failure)
        }
        try {
          awaitTerminal()
        } catch (failure: Throwable) {
          if (failure !== cancelled) cancelled.addSuppressed(failure)
        }
      }
      throw cancelled
    }
  }

  internal suspend fun awaitTerminal() {
    result.await()
  }

  /** Completes this request once; late or duplicate responses return false. */
  public fun complete(response: T): Boolean =
    finish(RequestState.COMPLETED, RequestResult.Completed(response), shouldCancelTransport = false)

  /** Fails this request once with a stable, non-sensitive failure category. */
  public fun fail(failureCode: FailureCode): Boolean =
    finish(RequestState.FAILED, RequestResult.Failed(failureCode), shouldCancelTransport = false)

  /** Cancels the pending transport and completes the request as cancelled. */
  public fun cancel(): Boolean =
    finish(RequestState.CANCELLED, RequestResult.Cancelled, shouldCancelTransport = true)

  internal fun attachTimeoutJob(job: Job) {
    if (!timeoutJob.compareAndSet(null, job)) {
      job.cancel()
      error("A request deadline job is already attached")
    }
    if (mutableSnapshot.value.state != RequestState.PENDING) job.cancel()
  }

  internal fun isDue(nowNanos: Long): Boolean =
    nowNanos - deadlineNanos >= 0L

  internal fun expireIfDue(nowNanos: Long): Boolean {
    if (!isDue(nowNanos)) return false
    return finish(RequestState.TIMED_OUT, RequestResult.TimedOut, shouldCancelTransport = true)
  }

  internal fun expireFromTimer(): Boolean =
    finish(RequestState.TIMED_OUT, RequestResult.TimedOut, shouldCancelTransport = true)

  private fun finish(
    terminalState: RequestState,
    terminalResult: RequestResult<T>,
    shouldCancelTransport: Boolean,
  ): Boolean {
    val deadline = synchronized(lock) {
      if (mutableSnapshot.value.state != RequestState.PENDING) return false
      mutableSnapshot.value = RequestSnapshot(id, RequestState.COMPLETING)
      timeoutJob.get()
    }
    deadline?.cancel()

    var cancellationFailure: Throwable? = null
    if (shouldCancelTransport) {
      try {
        cancelTransport()
      } catch (failure: Throwable) {
        cancellationFailure = failure
      }
    }

    synchronized(lock) {
      val finalState =
        if (cancellationFailure == null) terminalState else RequestState.FAILED
      val finalResult =
        if (cancellationFailure == null) {
          terminalResult
        } else {
          RequestResult.Failed(FailureCode.INTERNAL)
        }
      mutableSnapshot.value = RequestSnapshot(id, finalState)
      onTerminal(this)
      result.complete(finalResult)
    }

    cancellationFailure?.let { throw it }
    return true
  }
}
