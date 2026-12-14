package com.zerostudio.idea.flow.event.runtime.resource

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns resource leases for one lifecycle boundary and releases them in reverse acquisition order.
 *
 * Registering after shutdown or with a duplicate ID releases the offered resource before
 * reporting the registration failure, preventing an acquired resource from becoming unowned.
 */
public class ResourceLeaseRegistry {
  private enum class State { OPEN, CLOSING, CLOSED }

  private val mutex = Mutex()
  private val closeCompleted = CompletableDeferred<Unit>()
  private val leases = LinkedHashMap<String, ResourceLease>()
  private val leaseCount = AtomicInteger()
  private var state: State = State.OPEN

  public val size: Int
    get() = leaseCount.get()

  public suspend fun register(
    id: String,
    releaseResource: suspend () -> Unit,
  ): ResourceLease {
    require(id.isNotBlank()) { "Resource lease id must not be blank" }
    require(id.length <= 256) { "Resource lease id must be at most 256 characters" }

    val lease = ResourceLease(id, releaseResource, ::remove)
    val accepted = mutex.withLock {
      if (state != State.OPEN || leases.containsKey(id)) {
        false
      } else {
        leases[id] = lease
        leaseCount.incrementAndGet()
        true
      }
    }

    if (!accepted) {
      val rejection = IllegalStateException(
        "Cannot register resource lease '$id': the registry is closing or the id is already in use",
      )
      try {
        withContext(NonCancellable) { releaseResource() }
      } catch (cause: Throwable) {
        if (cause !== rejection) rejection.addSuppressed(cause)
      }
      throw rejection
    }
    return lease
  }

  public suspend fun close() {
    val toRelease = mutex.withLock {
      when (state) {
        State.OPEN -> {
          state = State.CLOSING
          leases.values.toList().asReversed().also {
            leases.clear()
            leaseCount.set(0)
          }
        }
        State.CLOSING, State.CLOSED -> null
      }
    }

    if (toRelease == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (lease in toRelease) {
        try {
          lease.release()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }

      mutex.withLock { state = State.CLOSED }
      val closeFailure = failure
      if (closeFailure == null) {
        closeCompleted.complete(Unit)
      } else {
        closeCompleted.completeExceptionally(closeFailure)
      }
    }

    failure?.let { throw it }
  }

  private suspend fun remove(lease: ResourceLease) {
    mutex.withLock {
      if (leases.remove(lease.id, lease)) leaseCount.decrementAndGet()
    }
  }

  private fun mergeFailure(current: Throwable?, next: Throwable): Throwable {
    if (current == null) return next
    if (current === next) return current
    current.addSuppressed(next)
    return current
  }
}
