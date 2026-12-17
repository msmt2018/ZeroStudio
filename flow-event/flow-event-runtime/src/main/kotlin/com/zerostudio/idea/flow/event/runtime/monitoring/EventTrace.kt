package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.ArrayDeque
import java.util.Collections

/** Bounded, payload-free trace snapshot in observation order. */
public data class EventTraceSnapshot(
  public val observations: List<RuntimeEventObservation>,
  public val capacity: Int,
)

/** Fixed-capacity trace storage; oldest observations are evicted when the bound is reached. */
internal class EventTrace(private val capacity: Int) {
  private val lock = Any()
  private val entries: ArrayDeque<RuntimeEventObservation>
  private val drops = EventDropCounter()

  init {
    require(capacity in 1..EventMonitor.MAX_TRACE_CAPACITY) {
      "trace capacity must be between 1 and ${EventMonitor.MAX_TRACE_CAPACITY}"
    }
    entries = ArrayDeque(capacity)
  }

  fun append(observation: RuntimeEventObservation) {
    synchronized(lock) {
      if (entries.size == capacity) {
        entries.removeFirst()
        drops.increment()
      }
      entries.addLast(observation)
    }
  }

  fun snapshot(): EventTraceSnapshot = synchronized(lock) {
    EventTraceSnapshot(Collections.unmodifiableList(entries.toList()), capacity)
  }

  val droppedCount: Long
    get() = drops.value
}
