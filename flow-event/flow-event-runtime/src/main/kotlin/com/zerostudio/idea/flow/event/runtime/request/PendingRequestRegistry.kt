package com.zerostudio.idea.flow.event.runtime.request

import com.zerostudio.idea.flow.event.contracts.common.RequestId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration

/** Lifecycle of a domain-owned pending request registry. */
public enum class RequestRegistryState {
  OPEN,
  CLOSING,
  CLOSED,
}

/**
 * Correlates pending requests by stable ID and owns their deadline jobs.
 *
 * The registry is in-process only. It never retries requests or treats a timeout as proof that a
 * remote operation did not complete.
 */
public class PendingRequestRegistry internal constructor(
  private val ownerScope: CoroutineScope,
  private val clock: MonotonicClock = MonotonicClock.SYSTEM,
) {
  private val mutex = Mutex()
  private val requests = ConcurrentHashMap<RequestId, PendingRequest<*>>()
  private val stateRef = AtomicReference(RequestRegistryState.OPEN)
  private val closeCompleted = CompletableDeferred<Unit>()

  public val state: RequestRegistryState
    get() = stateRef.get()

  public val size: Int
    get() = requests.size

  /**
   * Registers a request and starts its domain-owned deadline immediately.
   *
   * [cancelTransport] must initiate cancellation promptly without blocking. If it throws, the
   * request is finalized as an internal failure and the original exception is propagated.
   */
  public suspend fun <T : Any> open(
    id: RequestId,
    timeout: Duration,
    cancelTransport: () -> Unit,
  ): PendingRequest<T> = mutex.withLock {
    check(stateRef.get() == RequestRegistryState.OPEN && ownerScope.coroutineContext[Job]?.isActive == true) {
      "Cannot open a request on an inactive domain"
    }
    require(timeout.isFinite() && timeout.isPositive()) {
      "Request timeout must be a positive finite duration"
    }
    val timeoutNanos = timeout.inWholeNanoseconds
    require(timeoutNanos in 1L..(Long.MAX_VALUE / 2L)) {
      "Request timeout must be at least one nanosecond and less than half the monotonic counter range"
    }
    check(!requests.containsKey(id)) { "Request '${id.value}' is already pending" }

    val deadlineNanos = clock.nowNanos() + timeoutNanos
    val request = PendingRequest<T>(
      id = id,
      deadlineNanos = deadlineNanos,
      cancelTransport = cancelTransport,
      onTerminal = { terminal -> requests.remove(id, terminal) },
    )
    requests[id] = request
    val deadlineJob = ownerScope.launch {
      delay(timeout)
      request.expireFromTimer()
    }
    request.attachTimeoutJob(deadlineJob)
    request
  }

  public fun find(id: RequestId): PendingRequest<*>? = requests[id]

  /** Expires all requests due at the injected monotonic time; useful for deterministic owners. */
  public fun expireDueRequests(): Int {
    val nowNanos = clock.nowNanos()
    var expired = 0
    var failure: Throwable? = null
    for (request in requests.values) {
      try {
        if (request.expireIfDue(nowNanos)) expired++
      } catch (cause: Throwable) {
        if (request.snapshot.value.state != RequestState.PENDING) expired++
        failure = mergeFailure(failure, cause)
      }
    }
    failure?.let { throw it }
    return expired
  }

  public suspend fun close() = withContext(NonCancellable) {
    val requestsToCancel = mutex.withLock {
      when (stateRef.get()) {
        RequestRegistryState.CLOSED, RequestRegistryState.CLOSING -> null
        RequestRegistryState.OPEN -> {
          stateRef.set(RequestRegistryState.CLOSING)
          requests.values.toList()
        }
      }
    }

    if (requestsToCancel == null) {
      closeCompleted.await()
      return@withContext
    }

    var failure: Throwable? = null
    for (request in requestsToCancel) {
      try {
        request.cancel()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }
      try {
        request.awaitTerminal()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }
    }
    requests.clear()
    stateRef.set(RequestRegistryState.CLOSED)
    val closeFailure = failure
    if (closeFailure == null) {
      closeCompleted.complete(Unit)
    } else {
      closeCompleted.completeExceptionally(closeFailure)
    }
    failure?.let { throw it }
  }

  private fun mergeFailure(current: Throwable?, next: Throwable): Throwable {
    if (current == null) return next
    if (current === next) return current
    current.addSuppressed(next)
    return current
  }
}
