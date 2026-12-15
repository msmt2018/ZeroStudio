package com.zerostudio.idea.flow.event.android.dispatcher

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Android coroutine dispatchers for event adapters.
 *
 * These are execution contexts, not delivery guarantees. Event ordering must be established by
 * the event stream/dispatcher contract rather than by assuming that a dispatcher serializes
 * multiple producer coroutines.
 */
public object AndroidEventDispatchers {
  /** Main dispatcher; suitable for short UI-facing event handlers. */
  public val main: CoroutineDispatcher
    get() = Dispatchers.Main

  /** Main dispatcher with immediate execution when already on the main thread. */
  public val mainImmediate: CoroutineDispatcher
    get() = Dispatchers.Main.immediate

  /** Background dispatcher for blocking I/O boundaries only. */
  public val io: CoroutineDispatcher
    get() = Dispatchers.IO

  /** CPU-bound work dispatcher. */
  public val default: CoroutineDispatcher
    get() = Dispatchers.Default
}
