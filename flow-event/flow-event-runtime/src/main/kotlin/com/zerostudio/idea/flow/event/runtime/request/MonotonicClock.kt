package com.zerostudio.idea.flow.event.runtime.request

/** Monotonic time source used for request deadlines; wall-clock changes are irrelevant. */
public fun interface MonotonicClock {
  public fun nowNanos(): Long

  public companion object {
    public val SYSTEM: MonotonicClock = MonotonicClock(System::nanoTime)
  }
}
