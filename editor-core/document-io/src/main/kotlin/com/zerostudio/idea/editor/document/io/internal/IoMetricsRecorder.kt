package com.zerostudio.idea.editor.document.io.internal

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.LongAdder

data class IoMetricSnapshot(
  val operationCount: Long,
  val totalDurationNanos: Long,
  val totalBytes: Long,
  val failures: Long,
  val p50DurationNanos: Long,
  val p95DurationNanos: Long,
  val p99DurationNanos: Long,
  val minimumDurationNanos: Long,
  val maximumDurationNanos: Long,
)

class IoMetricsRecorder(private val latencySampleCapacity: Int = 2048) {
  private class MutableMetric(capacity: Int) {
    val operations = LongAdder()
    val duration = LongAdder()
    val bytes = LongAdder()
    val failures = LongAdder()
    val cursor = AtomicLong()
    val minimum = AtomicLong(Long.MAX_VALUE)
    val maximum = AtomicLong(0L)
    val latencies = AtomicLongArray(capacity)

    fun record(durationNanos: Long) {
      operations.increment()
      duration.add(durationNanos)
      minimum.getAndUpdate { minOf(it, durationNanos) }
      maximum.getAndUpdate { maxOf(it, durationNanos) }
      val index = Math.floorMod(cursor.getAndIncrement(), latencies.length().toLong()).toInt()
      latencies.set(index, durationNanos)
    }

    fun percentile(fraction: Double): Long {
      val count = minOf(operations.sum(), latencies.length().toLong()).toInt()
      if (count == 0) return 0L
      val samples = LongArray(count) { latencies.get(it) }
      samples.sort()
      val index = (kotlin.math.ceil(fraction * count).toInt() - 1).coerceIn(0, count - 1)
      return samples[index]
    }
  }

  private val metrics = ConcurrentHashMap<String, MutableMetric>()

  init { require(latencySampleCapacity > 0) }

  fun record(stage: String, durationNanos: Long, bytes: Long = 0L, failed: Boolean = false) {
    require(stage.isNotBlank() && durationNanos >= 0L && bytes >= 0L)
    val metric = metrics.computeIfAbsent(stage) { MutableMetric(latencySampleCapacity) }
    metric.record(durationNanos)
    metric.bytes.add(bytes)
    if (failed) metric.failures.increment()
  }

  fun snapshot(): Map<String, IoMetricSnapshot> = metrics.mapValues { (_, value) ->
    IoMetricSnapshot(
      operationCount = value.operations.sum(),
      totalDurationNanos = value.duration.sum(),
      totalBytes = value.bytes.sum(),
      failures = value.failures.sum(),
      p50DurationNanos = value.percentile(0.50),
      p95DurationNanos = value.percentile(0.95),
      p99DurationNanos = value.percentile(0.99),
      minimumDurationNanos = value.minimum.get().takeUnless { it == Long.MAX_VALUE } ?: 0L,
      maximumDurationNanos = value.maximum.get(),
    )
  }

  fun clear() = metrics.clear()
}