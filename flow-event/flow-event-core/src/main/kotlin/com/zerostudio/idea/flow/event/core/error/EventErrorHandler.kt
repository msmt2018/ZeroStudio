package com.zerostudio.idea.flow.event.core.error

/**
 * Receives failures raised at an individual subscriber boundary.
 *
 * The event stream does not prescribe logging, retry, persistence, or subscriber cancellation.
 * Implementations choose those policies explicitly. A handler is invoked in the failing
 * subscription's coroutine context; it must not launch detached work or block that context.
 *
 * If this callback throws, its exception is allowed to propagate to the subscription owner.
 * CancellationException must always propagate and must never be converted into a
 * [SubscriberFailure] or swallowed by an implementation.
 */
public fun interface EventErrorHandler {
  /** Reports one ordinary subscriber/filter exception with payload-free event context. */
  public suspend fun handle(failure: SubscriberFailure)
}
