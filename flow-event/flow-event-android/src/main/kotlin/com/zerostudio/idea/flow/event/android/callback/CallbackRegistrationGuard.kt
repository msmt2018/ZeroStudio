package com.zerostudio.idea.flow.event.android.callback

/** Serializes registration attachment and release across callback-flow cancellation races. */
internal class CallbackRegistrationGuard : AutoCloseable {
  private val lock = Any()
  private var attached = false
  private var closed = false
  private var registration: ListenerRegistration? = null

  fun attach(next: ListenerRegistration) {
    var closeImmediately = false
    val duplicate = synchronized(lock) {
      if (attached) {
        true
      } else {
        attached = true
        if (closed) {
          closeImmediately = true
        } else {
          registration = next
        }
        false
      }
    }

    if (duplicate) {
      val failure = IllegalStateException("A callback registration is already attached")
      try {
        next.close()
      } catch (cleanupFailure: Throwable) {
        failure.addSuppressed(cleanupFailure)
      }
      throw failure
    }

    if (closeImmediately) next.close()
  }

  override fun close() {
    val toClose = synchronized(lock) {
      if (closed) {
        null
      } else {
        closed = true
        registration.also { registration = null }
      }
    }
    toClose?.close()
  }
}
