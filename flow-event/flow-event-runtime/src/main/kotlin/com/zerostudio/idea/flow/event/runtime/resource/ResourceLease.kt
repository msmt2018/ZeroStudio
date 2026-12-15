package com.zerostudio.idea.flow.event.runtime.resource

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Idempotent asynchronous ownership of one resource release action.
 *
 * A release failure is terminal for this lease and is rethrown to every concurrent or subsequent
 * caller; the runtime does not silently retry a potentially partially completed disposal.
 */
public class ResourceLease internal constructor(
  public val id: String,
  private val releaseResource: suspend () -> Unit,
  private val onReleased: suspend (ResourceLease) -> Unit,
) {
  private val releaseStarted = AtomicBoolean(false)
  private val releaseCompleted = CompletableDeferred<Unit>()
  private val stateRef = AtomicReference(ResourceLeaseState.ACTIVE)

  public val state: ResourceLeaseState
    get() = stateRef.get()

  public suspend fun release() {
    if (!releaseStarted.compareAndSet(false, true)) {
      releaseCompleted.await()
      return
    }

    stateRef.set(ResourceLeaseState.RELEASING)
    withContext(NonCancellable) {
      try {
        releaseResource()
        onReleased(this@ResourceLease)
        stateRef.set(ResourceLeaseState.RELEASED)
        releaseCompleted.complete(Unit)
      } catch (cause: Throwable) {
        stateRef.set(ResourceLeaseState.UNAVAILABLE)
        releaseCompleted.completeExceptionally(cause)
        throw cause
      }
    }
  }
}
