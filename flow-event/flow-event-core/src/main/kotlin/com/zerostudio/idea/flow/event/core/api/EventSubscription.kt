package com.zerostudio.idea.flow.event.core.api

import kotlinx.coroutines.DisposableHandle

/**
 * Owns one managed collection of an event flow.
 *
 * A subscription is a child resource of its owner. Closing it must not cancel unrelated
 * subscriptions or the owner scope. Implementations must make [close] idempotent and must
 * release upstream registrations when collection terminates for any reason. A handle may own a
 * composed flow collecting from multiple upstream event streams as one lifecycle resource.
 */
public interface EventSubscription : AutoCloseable {
  /**
   * Starts a subscription created with [kotlinx.coroutines.CoroutineStart.LAZY].
   *
   * Returns true only when this call transitions the underlying job from new to active.
   * Returns false when it has already been started, completed, or cancelled. For subscriptions
   * created with any non-lazy start policy, the job is already started and this method returns
   * false.
   */
  public fun start(): Boolean

  /** Whether the underlying collection is currently running. */
  public val isActive: Boolean

  /** Whether the underlying collection has completed, failed, or been cancelled. */
  public val isCompleted: Boolean

  /**
   * Waits for natural completion, failure, or cancellation without changing subscription state.
   *
   * This method does not rethrow the collection failure; failure reporting follows the
   * subscription owner's configured coroutine exception policy.
   */
  public suspend fun join()

  /** Cancels this subscription and waits for upstream cleanup to finish. */
  public suspend fun cancelAndJoin()

  /** Idempotently requests cancellation of this subscription only. */
  override fun close()

  /**
   * Registers a callback invoked exactly once when the underlying subscription completes.
   *
   * If the subscription is already complete, the callback is invoked immediately. The returned
   * handle can unregister the callback before completion.
   */
  public fun invokeOnCompletion(handler: (cause: Throwable?) -> Unit): DisposableHandle
}
