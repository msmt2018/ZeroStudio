package com.zerostudio.idea.flow.event.core.util

import java.time.Instant

/**
 * Wall-clock source used only for event occurrence timestamps.
 *
 * This clock is not suitable for elapsed-time measurement, timeout deadlines, or ordering. Those
 * operations must use [MonotonicClock]. Implementations shared across threads must be thread-safe.
 */
public fun interface WallClock {
  public fun now(): Instant

  public companion object {
    /** System wall clock. */
    public val SYSTEM: WallClock = WallClock(Instant::now)
  }
}
