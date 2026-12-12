package com.zerostudio.idea.flow.event.core.delivery

/**
 * Declares how a producer behaves when downstream demand/capacity is insufficient.
 *
 * Backpressure and overflow are separate concerns: this policy governs producer flow control,
 * while [OverflowPolicy] describes the fate of an element at a full buffer. Implementations must
 * reject unsupported combinations instead of silently degrading delivery guarantees.
 */
public enum class BackpressurePolicy {
  /** Propagate capacity pressure by suspending the producer. */
  SUSPEND,

  /** Return an explicit failure/rejection immediately rather than suspending. */
  FAIL_FAST,

  /**
   * Do not apply producer-side flow control. This is only safe with an independently bounded or
   * explicitly loss-tolerant downstream strategy; it does not imply an unbounded queue.
   */
  NONE,
}
