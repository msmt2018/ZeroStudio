package com.zerostudio.idea.flow.event.core.subscription

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Idempotent lifecycle lease for a batch installed by [SubscriptionRegistry.registerAll].
 *
 * The registry removes all members while holding its writer lock and publishes one new immutable
 * routing snapshot. A dispatch that already captured the previous snapshot may finish visiting
 * those registrations; subsequent snapshots no longer contain them.
 */
public class SubscriptionRegistrationGroup internal constructor(
  public val size: Int,
  private var unregister: (() -> Unit)?,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  init {
    require(size >= 0) { "size must be non-negative" }
  }

  public val isClosed: Boolean
    get() = closed.get()

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    val action = unregister
    unregister = null
    action?.invoke()
  }
}
