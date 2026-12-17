package com.zerostudio.idea.flow.event.runtime.monitoring

/** Immutable view returned by [EventMonitor.snapshot]. */
public class EventMonitorSnapshot(
  metrics: List<RuntimeEventMetricSnapshot>,
  public val latency: EventLatencySnapshot,
  public val trace: EventTraceSnapshot,
  public val droppedObservationCount: Long,
  public val closed: Boolean,
) {
  public val metrics: List<RuntimeEventMetricSnapshot> = immutableSnapshotList(metrics)

  init {
    require(droppedObservationCount >= 0L)
    require(this.metrics.map { it.kind } == RuntimeEventKind.entries) {
      "metrics must contain every RuntimeEventKind exactly once in declaration order"
    }
    val metricSampleCount = this.metrics.fold(0L) { total, metric ->
      if (Long.MAX_VALUE - total < metric.totalCount) Long.MAX_VALUE else total + metric.totalCount
    }
    require(metricSampleCount == latency.sampleCount) {
      "metric totals must agree with the latency histogram sample count"
    }
    require(trace.observations.size.toLong() <= latency.sampleCount) {
      "retained trace observations cannot exceed the total observed sample count"
    }
  }

  public operator fun component1(): List<RuntimeEventMetricSnapshot> = metrics
  public operator fun component2(): EventLatencySnapshot = latency
  public operator fun component3(): EventTraceSnapshot = trace
  public operator fun component4(): Long = droppedObservationCount
  public operator fun component5(): Boolean = closed

  public fun copy(
    metrics: List<RuntimeEventMetricSnapshot> = this.metrics,
    latency: EventLatencySnapshot = this.latency,
    trace: EventTraceSnapshot = this.trace,
    droppedObservationCount: Long = this.droppedObservationCount,
    closed: Boolean = this.closed,
  ): EventMonitorSnapshot =
    EventMonitorSnapshot(metrics, latency, trace, droppedObservationCount, closed)

  override fun equals(other: Any?): Boolean =
    this === other || (other is EventMonitorSnapshot &&
      metrics == other.metrics &&
      latency == other.latency &&
      trace == other.trace &&
      droppedObservationCount == other.droppedObservationCount &&
      closed == other.closed)

  override fun hashCode(): Int {
    var result = metrics.hashCode()
    result = 31 * result + latency.hashCode()
    result = 31 * result + trace.hashCode()
    result = 31 * result + droppedObservationCount.hashCode()
    result = 31 * result + closed.hashCode()
    return result
  }

  override fun toString(): String =
    "EventMonitorSnapshot(metrics=$metrics, latency=$latency, trace=$trace, " +
      "droppedObservationCount=$droppedObservationCount, closed=$closed)"
}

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
