package com.zerostudio.idea.flow.event.runtime.monitoring

/** Immutable aggregate for one fixed Runtime operation kind. */
public data class RuntimeEventMetricSnapshot(
  public val kind: RuntimeEventKind,
  public val totalCount: Long,
  public val successCount: Long,
  public val failureCount: Long,
  public val totalDurationNanos: Long,
  public val maxDurationNanos: Long,
)

/** Fixed-cardinality counters; no topic, scope, user, or payload labels are accumulated. */
internal class EventMetrics {
  private data class MutableMetric(
    var total: Long = 0L,
    var success: Long = 0L,
    var failure: Long = 0L,
    var duration: Long = 0L,
    var maximum: Long = 0L,
  )

  private val lock = Any()
  private val metrics = RuntimeEventKind.entries.associateWith { MutableMetric() }

  fun record(observation: RuntimeEventObservation) {
    synchronized(lock) {
      val metric = metrics.getValue(observation.kind)
      metric.total = increment(metric.total)
      if (observation.succeeded) {
        metric.success = increment(metric.success)
      } else {
        metric.failure = increment(metric.failure)
      }
      metric.duration = saturatingAdd(metric.duration, observation.durationNanos)
      metric.maximum = maxOf(metric.maximum, observation.durationNanos)
    }
  }

  fun snapshot(): List<RuntimeEventMetricSnapshot> = synchronized(lock) {
    RuntimeEventKind.entries.map { kind ->
      val metric = metrics.getValue(kind)
      RuntimeEventMetricSnapshot(
        kind = kind,
        totalCount = metric.total,
        successCount = metric.success,
        failureCount = metric.failure,
        totalDurationNanos = metric.duration,
        maxDurationNanos = metric.maximum,
      )
    }
  }

  private fun increment(value: Long): Long =
    if (value == Long.MAX_VALUE) value else value + 1L

  private fun saturatingAdd(left: Long, right: Long): Long =
    if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}
