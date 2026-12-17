package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.Collections

/** Fixed-bucket latency histogram snapshot. Bounds are inclusive upper limits in nanoseconds. */
public data class EventLatencySnapshot(
  public val upperBoundsNanos: List<Long>,
  public val bucketCounts: List<Long>,
  public val sampleCount: Long,
)

/** Constant-memory latency histogram with no dynamic labels. */
internal class EventLatencyTracker {
  private val bounds = longArrayOf(
    100_000L,
    1_000_000L,
    10_000_000L,
    100_000_000L,
    1_000_000_000L,
  )
  private val counts = LongArray(bounds.size + 1)
  private var total = 0L

  @Synchronized
  fun record(durationNanos: Long) {
    val found = bounds.indexOfFirst { durationNanos <= it }
    val index = if (found < 0) counts.lastIndex else found
    if (counts[index] < Long.MAX_VALUE) counts[index]++
    if (total < Long.MAX_VALUE) total++
  }

  @Synchronized
  fun snapshot(): EventLatencySnapshot = EventLatencySnapshot(
    upperBoundsNanos = Collections.unmodifiableList(bounds.toList()),
    bucketCounts = Collections.unmodifiableList(counts.toList()),
    sampleCount = total,
  )
}
