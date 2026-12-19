package com.zerostudio.idea.flow.event.core.util

/** Monotonic time source for durations, deadlines, sampling and deterministic tests. */
public fun interface MonotonicClock {
  /** Returns an arbitrary-origin monotonic timestamp in nanoseconds. */
  public fun nowNanos(): Long

  public companion object {
    /** Production clock backed by the JVM monotonic time source. */
    @JvmField
    public val SYSTEM: MonotonicClock = MonotonicClock(System::nanoTime)
  }
}
