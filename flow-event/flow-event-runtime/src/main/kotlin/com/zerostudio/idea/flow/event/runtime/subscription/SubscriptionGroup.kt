package com.zerostudio.idea.flow.event.runtime.subscription

import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

/**
 * Owns a set of subscriptions as one lifecycle resource.
 *
 * Registration and close are serialized. A subscription offered after shutdown is cancelled
 * before [add] fails, so a race cannot leak an unowned collection.
 */
public class SubscriptionGroup {
  private enum class State { OPEN, CLOSING, CLOSED }

  private val mutex = Mutex()
  private val closeCompleted = CompletableDeferred<Unit>()
  private val handles = LinkedHashSet<SubscriptionHandle>()
  private val handleCount = AtomicInteger()
  private var state: State = State.OPEN

  public val size: Int
    get() = handleCount.get()

  public suspend fun add(handle: SubscriptionHandle) {
    val accepted = mutex.withLock {
      if (state != State.OPEN) {
        false
      } else {
        if (handles.add(handle)) handleCount.incrementAndGet()
        true
      }
    }

    if (!accepted) {
      handle.cancelAndJoin()
      error("Cannot add a subscription to a closing or closed group")
    }
  }

  public suspend fun close() {
    val toClose = mutex.withLock {
      when (state) {
        State.OPEN -> {
          state = State.CLOSING
          handles.toList().also {
            handles.clear()
            handleCount.set(0)
          }
        }
        State.CLOSING -> null
        State.CLOSED -> null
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

  private fun mergeFailure(current: Throwable?, next: Throwable): Throwable {
    if (current == null) return next
    if (current === next) return current
    current.addSuppressed(next)
    return current
  }
}
