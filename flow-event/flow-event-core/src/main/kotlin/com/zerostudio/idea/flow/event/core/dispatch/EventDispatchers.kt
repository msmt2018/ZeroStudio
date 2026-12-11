package com.zerostudio.idea.flow.event.core.dispatch

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Platform-neutral dispatcher policies. Android Main dispatching belongs in flow-event-android. */
public object EventDispatchers {
  /** No additional context switch; uses the collector's current coroutine context. */
  public val Inherit: EventDispatcher = EventDispatcher { action -> execute(action) }

  /** Dispatches callback work on Dispatchers.Default. */
  public val Default: EventDispatcher = EventDispatcher { action ->
    withContext(Dispatchers.Default) { execute(action) }
  }

  private suspend fun execute(action: suspend () -> Unit): EventDispatchResult =
    try {
      action()
      EventDispatchResult.Completed
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      EventDispatchResult.Failed(failure)
    }
}
