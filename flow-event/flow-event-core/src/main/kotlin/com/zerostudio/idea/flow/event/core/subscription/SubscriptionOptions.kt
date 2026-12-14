package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.error.EventErrorHandler
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import kotlinx.coroutines.CoroutineStart

/**
 * Controls one managed event subscription without changing the publisher's shared-buffer
 * semantics.
 *
 * Filtering and handling run sequentially in the subscription coroutine, preserving the order
 * observed by that collector. The same options apply to each envelope when a composed Flow is
 * collected through the managed Flow subscription API. A filter returning false discards the
 * envelope for this subscription only; it does not affect other subscribers or publisher
 * admission.
 *
 * [failurePolicy] applies to ordinary [Exception] failures thrown by either [filter] or the
 * subscriber callback. [kotlinx.coroutines.CancellationException] is always rethrown and is never
 * reported as a subscriber failure. JVM [Error] instances are not intercepted.
 *
 * [onFailure] is the compatibility callback and runs before [errorHandler]. Either reporting
 * callback is a terminal boundary: if it throws, the subscription terminates. When a reporting
 * callback throws an ordinary exception, the original subscriber failure is attached as
 * suppressed context to the reporting exception.
 */
public class SubscriptionOptions<T : Event>(
  public val start: CoroutineStart = CoroutineStart.DEFAULT,
  public val filter: suspend (EventEnvelope<T>) -> Boolean = { true },
  public val failurePolicy: SubscriptionFailurePolicy = SubscriptionFailurePolicy.CANCEL,
  public val onFailure: suspend (EventEnvelope<T>, Exception) -> Unit = { _, _ -> },
  public val errorHandler: EventErrorHandler? = null,
)

/**
 * Determines whether an ordinary subscriber exception terminates its collection.
 *
 * Cancellation is never governed by this policy.
 */
public enum class SubscriptionFailurePolicy {
  /** Report the failure, then terminate this subscription with the original exception. */
  CANCEL,

  /** Report the failure and continue with the next envelope. */
  CONTINUE,
}
