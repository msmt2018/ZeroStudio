package com.zerostudio.idea.flow.event.core.model

/**
 * Zero-based position of an event within one ordered topic/scope partition.
 *
 * This value is not a global clock and must not be compared across unrelated partitions. The
 * partition owner is responsible for monotonic assignment and for detecting exhaustion before
 * incrementing beyond [Long.MAX_VALUE].
 */
@JvmInline
public value class EventSequence(public val value: Long) {
  init {
    require(value >= 0L) { "EventSequence must be non-negative" }
  }
}
