package com.zerostudio.idea.flow.event.core.subscription

import java.util.concurrent.atomic.AtomicReference

/**
 * Idempotent lifecycle lease for a batch installed by [SubscriptionRegistry.registerAll].
 *
 * The release action is atomically claimed and cleared by the first closer. Concurrent or
 * repeated close calls cannot execute it more than once. The registry removes all members while
 * holding its writer lock and publishes one new immutable routing snapshot. A dispatch that
 * already captured the previous snapshot may finish visiting those registrations; subsequent
 * snapshots no longer contain them.
 */
public class SubscriptionRegistrationGroup internal constructor(
  public val size: Int,
  unregister: () -> Unit,
) : AutoCloseable {
  private val releaseAction = AtomicReference<(() -> Unit)?>(unregister)

  init {
    require(size >= 0) { "size must be non-negative" }
  }

  public val isClosed: Boolean
    get() = releaseAction.get() == null

  override fun close() {
    releaseAction.getAndSet(null)?.invoke()
  }
}
