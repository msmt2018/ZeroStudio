package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration

/**
 * Scope-hierarchy-aware extension of the basic event bus contract.
 *
 * The original [EventPublisher] and [EventSubscriber] APIs remain exact-scope APIs. This
 * interface makes hierarchy participation explicit at both ends: publishers identify the
 * event's complete immutable scope path, while subscribers choose exact or descendant matching.
 */
public interface ScopedEventBus : EventPublisher, EventSubscriber {
  /**
   * Publishes an event to every active subscription whose scope matches [eventScope].
   *
   * Matching subscriptions are visited nearest-scope-first. Each matching scope partition keeps
   * its own bounded SharedFlow buffer and sequence, so unrelated scopes do not share backpressure.
   * Fan-out is not a transaction: cancellation can occur after an earlier partition accepted the
   * event. Event identity should therefore be retained by callers that may retry after cancellation.
   */
  public suspend fun <T : Event> publishScoped(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope,
    metadata: EventMetadata,
  ): ScopedDeliveryResult

  /**
   * Attempts scope-aware admission within [timeout]. The deadline applies to the complete fan-out;
   * already accepted partitions are not rolled back if a later partition suspends or times out.
   */
  public suspend fun <T : Event> publishScopedWithTimeout(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope,
    metadata: EventMetadata,
    timeout: Duration,
  ): ScopedDeliveryResult {
    require(timeout.isPositive()) { "timeout must be positive" }
    return withTimeoutOrNull(timeout) {
      publishScoped(topic, event, eventScope, metadata)
    } ?: ScopedDeliveryResult.Rejected(RejectionReason.TIMEOUT)
  }

  /**
   * Attempts immediate fan-out without suspension.
   *
   * Every matching partition is attempted independently. [ScopedDeliveryResult.PartiallyAccepted]
   * explicitly reports when some partitions accepted the event while others rejected it; callers
   * must not interpret a partial result as an all-or-nothing failure.
   */
  public fun <T : Event> tryPublishScoped(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope,
    metadata: EventMetadata,
  ): ScopedDeliveryResult

  /**
   * Returns a cold flow for [subscriptionScope].
   *
   * EXACT is the default isolation boundary. SELF_AND_DESCENDANTS opts into events emitted by
   * children at any depth. Every collector registered with the same topic, scope ID and mode
   * shares that partition's bounded buffer.
   */
  public fun <T : Event> eventsScoped(
    topic: EventTopic<T>,
    subscriptionScope: EventScope,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
  ): Flow<EventEnvelope<T>>
}

/** Admission outcome for a scope-aware multi-partition fan-out. */
public sealed interface ScopedDeliveryResult {
  /** All currently active matching partitions accepted the event. */
  public data class Accepted(public val subscriberCount: Int) : ScopedDeliveryResult {
    init {
      require(subscriberCount > 0) { "Accepted delivery requires at least one subscriber" }
    }
  }

  /**
   * At least one partition accepted the event and at least one other partition rejected it.
   *
   * This is possible for non-suspending fan-out because independent bounded partitions cannot
   * reserve capacity atomically. [rejectionReason] identifies the first observed rejection.
   */
  public data class PartiallyAccepted(
    public val acceptedSubscriberCount: Int,
    public val rejectedPartitionCount: Int,
    public val rejectionReason: RejectionReason,
  ) : ScopedDeliveryResult {
    init {
      require(acceptedSubscriberCount > 0) {
        "Partially accepted delivery requires at least one accepting subscriber"
      }
      require(rejectedPartitionCount > 0) {
        "Partially accepted delivery requires at least one rejected partition"
      }
    }
  }

  /** No matching active subscription existed at the routing snapshot. */
  public data object NoSubscribers : ScopedDeliveryResult

  /** No matching partition could accept the event. */
  public data class Rejected(public val reason: RejectionReason) : ScopedDeliveryResult
}
