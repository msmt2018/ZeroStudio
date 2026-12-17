package com.zerostudio.idea.flow.event.runtime.monitoring

private fun saturatedMetricSum(left: Long, right: Long): Long =
  if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right

/** Immutable aggregate for one fixed Runtime operation kind. */
public data class RuntimeEventMetricSnapshot(
  public val kind: RuntimeEventKind,
  public val totalCount: Long,
  /** Operations that completed without throwing; not synonymous with accepted delivery. */
  public val successCount: Long,
  /** Operations that threw; publish admission outcomes are counted separately. */
  public val failureCount: Long,
  public val totalDurationNanos: Long,
  public val maxDurationNanos: Long,
  /** Number of publish calls accepted by every matching partition. */
  public val acceptedDeliveryCount: Long = 0L,
  /** Number of non-suspending fan-outs accepted by some but not all matching partitions. */
  public val partiallyAcceptedDeliveryCount: Long = 0L,
  /** Number of publish calls that found no matching subscribers. */
  public val noSubscriberCount: Long = 0L,
  /** Number of publish calls rejected by all matching partitions. */
  public val rejectedDeliveryCount: Long = 0L,
) {
  init {
    require(totalCount >= 0L && successCount >= 0L && failureCount >= 0L)
    require(totalDurationNanos >= 0L && maxDurationNanos >= 0L)
    require(maxDurationNanos <= totalDurationNanos)
    require(acceptedDeliveryCount >= 0L && partiallyAcceptedDeliveryCount >= 0L)
    require(noSubscriberCount >= 0L && rejectedDeliveryCount >= 0L)
    require(acceptedDeliveryCount <= totalCount)
    require(partiallyAcceptedDeliveryCount <= totalCount)
    require(noSubscriberCount <= totalCount)
    require(rejectedDeliveryCount <= totalCount)
    require(saturatedMetricSum(successCount, failureCount) == totalCount) {
      "successCount and failureCount must account for every recorded operation"
    }
    val deliveryCount = saturatedMetricSum(
      saturatedMetricSum(acceptedDeliveryCount, partiallyAcceptedDeliveryCount),
      saturatedMetricSum(noSubscriberCount, rejectedDeliveryCount),
    )
    require(deliveryCount <= totalCount) {
      "delivery outcome counters cannot exceed total operation count"
    }
    require(deliveryCount == 0L || kind == RuntimeEventKind.PUBLISH ||
      kind == RuntimeEventKind.TRY_PUBLISH) {
      "delivery outcome counters are valid only for publish operations"
    }
  }
}

/** Fixed-cardinality counters; no topic, scope, user, or payload labels are accumulated. */
internal class EventMetrics {
  private data class MutableMetric(
    var total: Long = 0L,
    var success: Long = 0L,
    var failure: Long = 0L,
    var duration: Long = 0L,
    var maximum: Long = 0L,
    var accepted: Long = 0L,
    var partiallyAccepted: Long = 0L,
    var noSubscribers: Long = 0L,
    var rejected: Long = 0L,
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
      when (observation.deliveryOutcome) {
        RuntimeEventDeliveryOutcome.ACCEPTED -> metric.accepted = increment(metric.accepted)
        RuntimeEventDeliveryOutcome.PARTIALLY_ACCEPTED ->
          metric.partiallyAccepted = increment(metric.partiallyAccepted)
        RuntimeEventDeliveryOutcome.NO_SUBSCRIBERS -> metric.noSubscribers = increment(metric.noSubscribers)
        RuntimeEventDeliveryOutcome.REJECTED -> metric.rejected = increment(metric.rejected)
        null -> Unit
      }
    }
  }

  fun snapshot(): List<RuntimeEventMetricSnapshot> = synchronized(lock) {
    immutableSnapshotList(RuntimeEventKind.entries.map { kind ->
      val metric = metrics.getValue(kind)
      RuntimeEventMetricSnapshot(
        kind = kind,
        totalCount = metric.total,
        successCount = metric.success,
        failureCount = metric.failure,
        totalDurationNanos = metric.duration,
        maxDurationNanos = metric.maximum,
        acceptedDeliveryCount = metric.accepted,
        partiallyAcceptedDeliveryCount = metric.partiallyAccepted,
        noSubscriberCount = metric.noSubscribers,
        rejectedDeliveryCount = metric.rejected,
      )
    })
  }

  private fun increment(value: Long): Long =
    if (value == Long.MAX_VALUE) value else value + 1L

  private fun saturatingAdd(left: Long, right: Long): Long =
    if (Long.MAX_VALUE - left < right) Long.MAX_VALUE else left + right
}
