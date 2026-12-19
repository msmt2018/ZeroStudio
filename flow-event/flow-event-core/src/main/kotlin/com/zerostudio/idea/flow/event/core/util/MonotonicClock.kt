package com.zerostudio.idea.flow.event.core.util

import kotlinx.coroutines.delay

/**
 * Monotonic time source for durations, deadlines, sampling and deterministic tests.
 *
 * Implementations used by virtual-time tests should override [awaitUntil] and resume waiters when
 * virtual time reaches the requested deadline. Production implementations can use the default
 * cooperative delay loop.
 */
public fun interface MonotonicClock {
  /** Returns an arbitrary-origin monotonic timestamp in nanoseconds. */
  public fun nowNanos(): Long

  /**
   * Suspends until [deadlineNanos] is reached according to this clock.
   *
   * The default implementation polls the monotonic source with millisecond coroutine delays.
   * Durations are bounded to half the signed range so subtraction remains safe across nanoTime
   * wraparound.
   */
  public suspend fun awaitUntil(deadlineNanos: Long) {
    while (true) {
      val remaining = deadlineNanos - nowNanos()
      if (remaining <= 0L) return
      val millis = (remaining / NANOS_PER_MILLISECOND).coerceAtLeast(1L)
      delay(millis)
    }
  }

  public companion object {
    /** Production clock backed by the JVM monotonic time source. */
    @JvmField
    public val SYSTEM: MonotonicClock = MonotonicClock(System::nanoTime)

    @JvmField
    public val MAX_SAFE_INTERVAL_NANOS: Long = Long.MAX_VALUE / 2L
    private const val NANOS_PER_MILLISECOND: Long = 1_000_000L
  }
}
