package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.concurrent.atomic.AtomicLong

/** Saturating counter for observations that could not be retained or delivered. */
internal class EventDropCounter {
  private val count = AtomicLong()

  val value: Long
    get() = count.get()

  fun increment() {
    count.updateAndGet { current -> if (current == Long.MAX_VALUE) current else current + 1L }
  }
}
