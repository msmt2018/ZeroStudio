package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.ArrayDeque

/** Bounded, payload-free trace snapshot in observation order. */
public class EventTraceSnapshot(
  observations: List<RuntimeEventObservation>,
  public val capacity: Int,
) {
  public val observations: List<RuntimeEventObservation> = immutableSnapshotList(observations)

  init {
    require(capacity in 1..EventMonitor.MAX_TRACE_CAPACITY)
    require(this.observations.size <= capacity)
  }

  public operator fun component1(): List<RuntimeEventObservation> = observations
  public operator fun component2(): Int = capacity

  public fun copy(
    observations: List<RuntimeEventObservation> = this.observations,
    capacity: Int = this.capacity,
  ): EventTraceSnapshot = EventTraceSnapshot(observations, capacity)

  override fun equals(other: Any?): Boolean =
    this === other || (other is EventTraceSnapshot &&
      observations == other.observations && capacity == other.capacity)

  override fun hashCode(): Int = 31 * observations.hashCode() + capacity

  override fun toString(): String =
    "EventTraceSnapshot(observations=$observations, capacity=$capacity)"
}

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
    EventTraceSnapshot(entries.toList(), capacity)
  }

  val droppedCount: Long
    get() = drops.value
}
