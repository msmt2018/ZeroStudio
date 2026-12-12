package com.zerostudio.idea.flow.event.core.model

/**
 * Monotonic, non-negative revision of an event-producing aggregate or stream.
 *
 * [EventVersion] is distinct from [EventSequence] and schemaVersion:
 * - an event sequence orders deliveries within one topic/scope partition;
 * - a schema version identifies the payload contract;
 * - an event version identifies the state revision represented by a domain event.
 *
 * The core does not assign versions automatically. The owning aggregate or repository must
 * allocate them atomically and preserve the same revision across all events describing one
 * committed state transition.
 */
@JvmInline
public value class EventVersion(public val value: Long) : Comparable<EventVersion> {
  init {
    require(value >= 0L) { "EventVersion must be non-negative" }
  }

  override fun compareTo(other: EventVersion): Int = value.compareTo(other.value)

  /**
   * Returns the immediately following revision.
   *
   * Fails rather than wrapping at [Long.MAX_VALUE], because wraparound would violate monotonicity.
   */
  public fun next(): EventVersion {
    check(value < Long.MAX_VALUE) { "EventVersion overflow" }
    return EventVersion(value + 1L)
  }

  public companion object {
    /** Initial revision before the first committed transition. */
    public val Initial: EventVersion = EventVersion(0L)
  }
}
