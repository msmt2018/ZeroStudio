package com.zerostudio.idea.flow.event.android.callback

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns one external callback/listener registration.
 *
 * Implementations returned by [once] are idempotent and safe to close from a callback thread,
 * a coroutine cancellation path, or a lifecycle teardown path concurrently.
 */
public fun interface ListenerRegistration : AutoCloseable {
  override fun close()

  public companion object {
    /**
     * Wraps an unregister action so it is invoked at most once.
     *
     * The action should only detach the listener. It must not block waiting for callbacks already
     * in flight; callbackFlow collection cleanup is not a callback-drain barrier.
     */
    public fun once(unregister: () -> Unit): ListenerRegistration {
      val closed = AtomicBoolean(false)
      return ListenerRegistration {
        if (closed.compareAndSet(false, true)) unregister()
      }
    }
  }
}
