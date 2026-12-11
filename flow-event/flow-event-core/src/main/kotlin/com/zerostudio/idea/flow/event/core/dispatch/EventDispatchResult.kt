package com.zerostudio.idea.flow.event.core.dispatch

/** Result of executing one subscriber callback. */
public sealed interface EventDispatchResult {
  public data object Completed : EventDispatchResult
  public data class Failed(public val cause: Throwable) : EventDispatchResult
}
