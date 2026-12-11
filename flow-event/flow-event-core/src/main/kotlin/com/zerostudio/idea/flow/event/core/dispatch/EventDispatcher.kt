package com.zerostudio.idea.flow.event.core.dispatch

/** Executes subscriber work. CancellationException must always propagate unchanged. */
public fun interface EventDispatcher {
  public suspend fun dispatch(action: suspend () -> Unit): EventDispatchResult
}
