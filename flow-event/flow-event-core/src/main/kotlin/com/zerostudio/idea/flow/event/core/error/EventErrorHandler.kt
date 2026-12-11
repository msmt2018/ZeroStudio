package com.zerostudio.idea.flow.event.core.error

/** Handles callback failures without swallowing coroutine cancellation. */
public fun interface EventErrorHandler {
  public suspend fun onFailure(failure: SubscriberFailure): SubscriberFailureAction

  public companion object {
    /** Default: fail the affected subscription and report through its coroutine context. */
    public val Propagate: EventErrorHandler =
      EventErrorHandler { SubscriberFailureAction.PROPAGATE }

    /** Explicit best-effort policy for subscribers that can safely continue after a bad event. */
    public val Continue: EventErrorHandler =
      EventErrorHandler { SubscriberFailureAction.CONTINUE }
  }
}
