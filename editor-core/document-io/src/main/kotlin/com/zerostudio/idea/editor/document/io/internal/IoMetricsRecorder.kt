package com.zerostudio.idea.editor.document.io.internal

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.LongAdder

data class IoMetricSnapshot(
  val operationCount: Long,
  val totalDurationNanos: Long,
  val totalBytes: Long,
  val failures: Long,
)

class IoMetricsRecorder {
  private data class MutableMetric(
    val operations: LongAdder = LongAdder(),
    val duration: LongAdder = LongAdder(),
    val bytes: LongAdder = LongAdder(),
    val failures: LongAdder = LongAdder(),
  )
  private val metrics = ConcurrentHashMap<String, MutableMetric>()

  fun record(stage: String, durationNanos: Long, bytes: Long = 0L, failed: Boolean = false) {
    require(stage.isNotBlank() && durationNanos >= 0L && bytes >= 0L)
    val metric = metrics.computeIfAbsent(stage) { MutableMetric() }
    metric.operations.increment()
    metric.duration.add(durationNanos)
    metric.bytes.add(bytes)
    if (failed) metric.failures.increment()
  }

  fun snapshot(): Map<String, IoMetricSnapshot> = metrics.mapValues { (_, value) ->
    IoMetricSnapshot(
      value.operations.sum(), value.duration.sum(), value.bytes.sum(), value.failures.sum(),
    )
  }

  fun clear() = metrics.clear()
}