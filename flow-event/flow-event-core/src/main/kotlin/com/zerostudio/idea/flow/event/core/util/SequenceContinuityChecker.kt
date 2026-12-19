package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.model.EventSequence

/** Result of comparing an observed sequence with the next expected partition sequence. */
public sealed interface SequenceCheckResult {
  public data object First : SequenceCheckResult
  public data object CONTIGUOUS : SequenceCheckResult
  public data object DUPLICATE : SequenceCheckResult
  public data object OUT_OF_ORDER : SequenceCheckResult
  public data class GAP(val expected: EventSequence, val actual: EventSequence) : SequenceCheckResult
}

/**
 * Stateful, thread-safe continuity checker for one ordered stream.
 *
 * The checker retains only the last accepted sequence. It does not buffer events or repair gaps.
 * Callers should create one checker per independently ordered partition.
 */
public class SequenceContinuityChecker(
  initialExpected: EventSequence? = null,
) {
  private var nextExpected: Long? = initialExpected?.value

  @Synchronized
  public fun observe(actual: EventSequence): SequenceCheckResult {
    val expected = nextExpected
    if (expected == null) {
      nextExpected = successorOrNull(actual.value)
      return SequenceCheckResult.First
    }
    val value = actual.value
    val result = when {
      value == expected - 1L -> SequenceCheckResult.DUPLICATE
      value < expected -> SequenceCheckResult.OUT_OF_ORDER
      value > expected -> SequenceCheckResult.GAP(EventSequence(expected), actual)
      else -> SequenceCheckResult.CONTIGUOUS
    }
    if (value >= expected) nextExpected = successorOrNull(value)
    return result
  }

  @Synchronized
  public fun reset(expected: EventSequence? = null) {
    nextExpected = expected?.value
  }

  private fun successorOrNull(value: Long): Long? =
    if (value == Long.MAX_VALUE) null else value + 1L
}
