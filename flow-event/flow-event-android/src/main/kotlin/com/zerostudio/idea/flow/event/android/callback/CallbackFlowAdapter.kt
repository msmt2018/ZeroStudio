package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow

/**
 * Converts a callback-based API into a cold, bounded Flow.
 *
 * Each collector installs one listener and owns its registration. The listener must call the
 * supplied emitter from any thread; it never suspends. If the bounded channel cannot accept an
 * item, the flow is failed instead of silently dropping a callback. Collection cancellation
 * always unregisters the listener.
 *
 * [register] must either return a registration for a successfully installed listener or throw
 * without leaving a listener installed.
 */
public fun <T : Any> callbackFlowFromListener(
  capacity: Int = Channel.BUFFERED,
  register: (emit: (T) -> Boolean) -> ListenerRegistration,
): Flow<T> {
  require(capacity == Channel.BUFFERED || capacity in 0..MAX_CALLBACK_BUFFER_CAPACITY) {
    "capacity must be Channel.BUFFERED or between 0 and $MAX_CALLBACK_BUFFER_CAPACITY"
  }

  return callbackFlow {
    val registration = register { value ->
      val result = trySend(value)
      when {
        result.isSuccess -> true
        result.isClosed -> false
        else -> {
          close(
            CallbackFlowOverflowException(
              "Callback Flow buffer is full (capacity=$capacity); refusing silent event loss",
            ),
          )
          false
        }
      }
    }

    awaitClose { registration.close() }
  }.buffer(capacity)
}

private const val MAX_CALLBACK_BUFFER_CAPACITY: Int = 65_536

/** Raised when an external callback outruns its bounded Flow collector. */
public class CallbackFlowOverflowException(
  message: String,
) : IllegalStateException(message)
