package com.zerostudio.idea.flow.event.core.subscription

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/**
 * One-shot barrier indicating that a subscription has attached to its upstream source.
 *
 * Producers may await [awaitReady] before publishing the first event. The mutable completion
 * capability remains private; callers receive only a read-only [Deferred]. No polling or spinning
 * is required. Completion is owned by the subscription implementation.
 */
public class SubscriptionReadiness {
  private val ready = CompletableDeferred<Unit>()

  public fun asDeferred(): Deferred<Unit> = ready

  public suspend fun awaitReady(): Unit = ready.await()

  /** Completes the barrier after the upstream collector has registered. */
  public fun markReady(): Boolean = ready.complete(Unit)

  /** Fails the barrier if registration terminates before becoming ready. */
  public fun fail(cause: Throwable): Boolean = ready.completeExceptionally(cause)
}
