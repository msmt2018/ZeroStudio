package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/**
 * Adapts a callback listener into a bounded cold Flow.
 *
 * A full buffer closes the flow with [CallbackBufferOverflowException] instead of silently
 * dropping a callback. Registration must return an unregister handle even if it invokes the
 * listener synchronously; if registration throws after a partial attach, it must roll that attach
 * back before throwing. Closing the collection unregisters the listener exactly once.
 */
public class CallbackFlowAdapter<T>(
  private val bufferCapacity: Int = DEFAULT_BUFFER_CAPACITY,
) {
  public companion object {
    public const val DEFAULT_BUFFER_CAPACITY: Int = 64
  }

  init {
    require(bufferCapacity > 0) { "Callback Flow buffer capacity must be positive" }
  }

  public fun asFlow(
    register: (listener: (T) -> Unit) -> ListenerRegistration,
  ): Flow<T> = callbackFlow {
    val registrationGuard = CallbackRegistrationGuard()
    try {
      registrationGuard.attach(
        register { value ->
          if (trySend(value).isFailure) {
            channel.close(CallbackBufferOverflowException(bufferCapacity))
          }
        },
      )
      awaitClose { registrationGuard.close() }
    } finally {
      registrationGuard.close()
    }
  }.buffer(bufferCapacity)
}
