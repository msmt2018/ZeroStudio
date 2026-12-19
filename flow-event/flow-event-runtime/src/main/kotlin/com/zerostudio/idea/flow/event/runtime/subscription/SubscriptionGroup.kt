package com.zerostudio.idea.flow.event.runtime.subscription

import com.zerostudio.idea.flow.event.core.subscription.CompletionAwareSubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Owns a set of subscriptions as one lifecycle resource.
 *
 * Terminal subscriptions are removed as soon as their underlying Job completes, so [size]
 * represents currently owned, non-terminal subscriptions rather than historical registrations.
 * Registration, completion callbacks and close are serialized by [lock].
 */
public class SubscriptionGroup {
  private enum class State { OPEN, CLOSING, CLOSED }

  private val lock = Any()
  private val closeCompleted = CompletableDeferred<Unit>()
  private val handles = LinkedHashSet<SubscriptionHandle>()
  private var state: State = State.OPEN

  public val size: Int
    get() = synchronized(lock) {
      handles.removeAll { it.isCompleted }
      handles.size
    }

  public suspend fun add(handle: SubscriptionHandle) {
    val accepted = synchronized(lock) {
      if (state != State.OPEN) {
        false
      } else if (!handles.add(handle)) {
        true
      } else {
        // Job.invokeOnCompletion may invoke synchronously when the Job is already complete.
        // Java monitor reentrancy makes that safe; the callback also checks set membership.
        (handle as? CompletionAwareSubscriptionHandle)?.invokeOnCompletion {
          synchronized(lock) {
            handles.remove(handle)
          }
        }
        true
      }
    }

    if (!accepted) {
      handle.cancelAndJoin()
      error("Cannot add a subscription to a closing or closed group")
    }
  }

  public suspend fun close() {
    val toClose = synchronized(lock) {
      if (state != State.OPEN) {
        null
      } else {
        state = State.CLOSING
        handles.toList().also { handles.clear() }
      }
    }

    if (toClose == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (handle in toClose) {
        try {
          handle.cancelAndJoin()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }

      synchronized(lock) { state = State.CLOSED }
      val closeFailure = failure
      if (closeFailure == null) {
        closeCompleted.complete(Unit)
      } else {
        closeCompleted.completeExceptionally(closeFailure)
      }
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
