package com.zerostudio.idea.flow.event.android.callback

/** Owns exactly one platform listener registration. Closing must unregister that listener. */
public fun interface ListenerRegistration : AutoCloseable {
  override fun close()
}
