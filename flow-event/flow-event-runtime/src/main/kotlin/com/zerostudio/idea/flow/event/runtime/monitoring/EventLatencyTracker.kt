package com.zerostudio.idea.flow.event.runtime.monitoring

/** Fixed-bucket latency histogram snapshot. Bounds are inclusive upper limits in nanoseconds. */
public class EventLatencySnapshot(
  upperBoundsNanos: List<Long>,
  bucketCounts: List<Long>,
  public val sampleCount: Long,
) {
  public val upperBoundsNanos: List<Long> = immutableSnapshotList(upperBoundsNanos)
  public val bucketCounts: List<Long> = immutableSnapshotList(bucketCounts)

  init {
    require(sampleCount >= 0L)
    require(this.upperBoundsNanos.all { it >= 0L })
    require(this.upperBoundsNanos.zipWithNext().all { (left, right) -> left < right })
    require(this.bucketCounts.size == this.upperBoundsNanos.size + 1)
    require(this.bucketCounts.all { it >= 0L && it <= sampleCount })
    val bucketSampleCount = this.bucketCounts.fold(0L) { total, count ->
      if (Long.MAX_VALUE - total < count) Long.MAX_VALUE else total + count
    }
    require(bucketSampleCount == sampleCount) {
      "bucket counts must account for every latency sample"
    }
  }

  public operator fun component1(): List<Long> = upperBoundsNanos
  public operator fun component2(): List<Long> = bucketCounts
  public operator fun component3(): Long = sampleCount

  public fun copy(
    upperBoundsNanos: List<Long> = this.upperBoundsNanos,
    bucketCounts: List<Long> = this.bucketCounts,
    sampleCount: Long = this.sampleCount,
  ): EventLatencySnapshot = EventLatencySnapshot(upperBoundsNanos, bucketCounts, sampleCount)

  override fun equals(other: Any?): Boolean =
    this === other || (other is EventLatencySnapshot &&
      upperBoundsNanos == other.upperBoundsNanos &&
      bucketCounts == other.bucketCounts &&
      sampleCount == other.sampleCount)

  override fun hashCode(): Int {
    var result = upperBoundsNanos.hashCode()
    result = 31 * result + bucketCounts.hashCode()
    result = 31 * result + sampleCount.hashCode()
    return result
  }

  override fun toString(): String =
    "EventLatencySnapshot(upperBoundsNanos=$upperBoundsNanos, bucketCounts=$bucketCounts, sampleCount=$sampleCount)"
}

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
    require(durationNanos >= 0L) { "durationNanos must be non-negative" }
    val found = bounds.indexOfFirst { durationNanos <= it }
    val index = if (found < 0) counts.lastIndex else found
    if (counts[index] < Long.MAX_VALUE) counts[index]++
    if (total < Long.MAX_VALUE) total++
  }

  @Synchronized
  fun snapshot(): EventLatencySnapshot = EventLatencySnapshot(
    upperBoundsNanos = bounds.toList(),
    bucketCounts = counts.toList(),
    sampleCount = total,
  )
}
