package com.zerostudio.idea.flow.event.core.api

/**
 * Owns one active collection of an event stream.
 *
 * A subscription is a child resource of its owner. Closing it must not cancel unrelated
 * subscriptions or the owner scope. Implementations must make [close] idempotent and must
 * release upstream registrations when collection terminates for any reason.
 */
public interface EventSubscription : AutoCloseable {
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
}
