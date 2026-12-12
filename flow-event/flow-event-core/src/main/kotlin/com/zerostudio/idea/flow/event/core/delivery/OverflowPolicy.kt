package com.zerostudio.idea.flow.event.core.delivery

/**
 * Declares the intended behavior when a delivery buffer cannot accept another element.
 *
 * Policies are deliberately backend-neutral. A stream implementation must validate support and
 * report rejection/drop accounting honestly; it must not map a lossy policy to a primitive that
 * cannot expose the resulting loss. In particular, RESYNC is an application recovery protocol,
 * not a kotlinx.coroutines BufferOverflow value.
 */
public enum class OverflowPolicy {
  /** Suspend the producer until capacity becomes available. */
  SUSPEND,

  /** Evict the oldest buffered element; only valid for explicitly loss-tolerant traffic. */
  DROP_OLDEST,

  /** Reject/drop the newly offered element; the caller must be able to observe this outcome. */
  DROP_LATEST,

  /** Keep only the most recent state value; intermediate values are intentionally conflated. */
  CONFLATE,

  /** Fail fast without waiting when the buffer is full. */
  REJECT,

  /** Signal a detected gap and require the domain to restore from an authoritative snapshot. */
  RESYNC,
}
