package com.zerostudio.idea.flow.event.core.subscription

/** Idempotent resource handle; implementations must release owned registrations exactly once. */
public fun interface SubscriptionHandle : AutoCloseable {
  override fun close()

  public companion object {
    public val Empty: SubscriptionHandle = SubscriptionHandle { }
  }
}
