package com.zerostudio.idea.flow.event.core.subscription

import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll

/**
 * Handle for one managed event subscription.
 *
 * [close] and [cancel] request cancellation and are idempotent. [join] suspends
 * until the subscription coroutine has completed, which is useful when a scope
 * is being torn down and its resources must not outlive the owner.
 *
 * The handle never owns or cancels the caller's parent CoroutineScope.
 */
public fun interface SubscriptionHandle : AutoCloseable {
  override fun close()

  /** Alias that makes cancellation intent explicit at call sites. */
  public fun cancel(): Unit = close()

  /** Waits for termination when the implementation exposes a backing Job. */
  public suspend fun join(): Unit = Unit

  /**
   * Requests cancellation and waits until this subscription has fully terminated.
   *
   * Unlike [close], this is a suspending lifecycle operation and should be used when
   * the owner must not release dependent resources before upstream cleanup completes.
   */
  public suspend fun cancelAndJoin() {
    cancel()
    join()
  }

  public companion object {
    /** No-op handle for APIs that have no active registration. */
    public val Empty: SubscriptionHandle = SubscriptionHandle { }
  }
}

/** Internal Job-backed implementation shared by subscription factories. */
internal class JobSubscriptionHandle(
  private val job: Job,
  private val releaseRegistration: () -> Unit,
) : SubscriptionHandle {
  override fun close() {
    releaseRegistration()
    job.cancel()
  }

  override fun cancel() = close()

  override suspend fun join() {
    job.join()
  }
}
