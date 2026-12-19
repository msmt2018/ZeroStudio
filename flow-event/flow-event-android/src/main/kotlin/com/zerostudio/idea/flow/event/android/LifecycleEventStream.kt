package com.zerostudio.idea.flow.event.android

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.android.callback.CallbackFlowOverflowException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Immutable lifecycle callback fact emitted by [Lifecycle.asEventFlow].
 *
 * The signal contains only AndroidX enum values. It never retains the LifecycleOwner,
 * Activity, Fragment, View or Context that produced the callback.
 */
public data class LifecycleSignal(
  val event: Lifecycle.Event,
  val stateAfterEvent: Lifecycle.State,
)

/**
 * Converts lifecycle callbacks into a cold Flow.
 *
 * Every collector owns exactly one observer registration. Collection cancellation removes
 * that observer in [awaitClose]. The callback uses trySend and closes the flow if an event
 * cannot be admitted, so lifecycle transitions are never silently reported as delivered.
 *
 * ON_ANY is an observer wildcard rather than a real transition and is intentionally omitted.
 * ON_DESTROY is emitted before the flow is closed.
 */
public fun Lifecycle.asEventFlow(): Flow<LifecycleSignal> = callbackFlow {
  val observer = LifecycleEventObserver { source: LifecycleOwner, event: Lifecycle.Event ->
    if (event == Lifecycle.Event.ON_ANY) return@LifecycleEventObserver

    val result = trySend(
      LifecycleSignal(
        event = event,
        stateAfterEvent = source.lifecycle.currentState,
      ),
    )
    if (result.isClosed) {
      return@LifecycleEventObserver
    } else if (result.isFailure) {
      close(
        CallbackFlowOverflowException(
          "Lifecycle Flow buffer is full; refusing silent loss of lifecycle transitions",
        ),
      )
    } else if (event == Lifecycle.Event.ON_DESTROY) {
      close()
    }
  }

  addObserver(observer)
  // LifecycleRegistry does not replay ON_DESTROY to observers registered after destruction.
  // Complete immediately in that case; otherwise the cold Flow would remain suspended forever.
  if (currentState == Lifecycle.State.DESTROYED) close()
  awaitClose { removeObserver(observer) }
}
