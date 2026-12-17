package com.zerostudio.idea.flow.event.runtime.monitoring

/** Immutable view returned by [EventMonitor.snapshot]. */
public data class EventMonitorSnapshot(
  public val metrics: List<RuntimeEventMetricSnapshot>,
  public val latency: EventLatencySnapshot,
  public val trace: EventTraceSnapshot,
  public val droppedObservationCount: Long,
  public val closed: Boolean,
)

/**
 * Bounded, payload-free Runtime observer.
 *
 * Metric dimensions are a fixed enum; latency storage is a fixed histogram; trace storage has a
 * caller-configured hard capacity. This component starts no coroutine, timer, collector, or I/O.
 *
 * Observation admission, snapshot creation and close are serialized by one owner lock. A snapshot
 * therefore cannot combine counters from one observation with a trace that predates that same
 * observation, and close is a barrier after which no later observation mutates retained state.
 */
public class EventMonitor(
  traceCapacity: Int = DEFAULT_TRACE_CAPACITY,
) : RuntimeEventObserver {
  private val lock = Any()
  private var closed = false
  private val metrics = EventMetrics()
  private val latency = EventLatencyTracker()
  private val trace = EventTrace(traceCapacity)
  private val dropped = EventDropCounter()

  override fun onObservation(observation: RuntimeEventObservation) {
    synchronized(lock) {
      if (closed) {
        dropped.increment()
        return
      }
      metrics.record(observation)
      latency.record(observation.durationNanos)
      trace.append(observation)
    }
  }

  public fun snapshot(): EventMonitorSnapshot = synchronized(lock) {
    val traceDrops = trace.droppedCount
    val ownDrops = dropped.value
    val combinedDrops = if (Long.MAX_VALUE - ownDrops < traceDrops) {
      Long.MAX_VALUE
    } else {
      ownDrops + traceDrops
    }
    EventMonitorSnapshot(
      metrics = metrics.snapshot(),
      latency = latency.snapshot(),
      trace = trace.snapshot(),
      droppedObservationCount = combinedDrops,
      closed = closed,
    )
  }

  override fun close() {
    synchronized(lock) {
      closed = true
    }
  }

  public companion object {
    public const val DEFAULT_TRACE_CAPACITY: Int = 256
    /** Maximum retained observations, preventing caller-selected trace allocation from becoming unbounded. */
    public const val MAX_TRACE_CAPACITY: Int = 4_096
  }
}
