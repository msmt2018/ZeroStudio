package com.zerostudio.idea.flow.event.runtime.monitoring

import com.zerostudio.idea.flow.event.runtime.hub.HubState

/**
 * Allow-listed diagnostics projection.
 *
 * The snapshot contains aggregate Hub/Core counters and fixed-cardinality monitor metrics only.
 * It deliberately excludes Domain/Scope IDs, Topic IDs, traces, event payloads, exception data,
 * file paths, user/account identities and dynamic labels.
 */
public class DiagnosticsEventSnapshot(
  metrics: List<RuntimeEventMetricSnapshot>,
  public val latency: EventLatencySnapshot,
  public val droppedObservationCount: Long,
  public val capturedAtNanos: Long,
  public val hubState: HubState,
  public val domainCount: Int,
  public val activeSubscriptionCount: Int,
  public val activeOperationCount: Int,
  public val pendingRequestCount: Int,
  public val resourceLeaseCount: Int,
  public val coreQueue: CoreQueueSnapshot?,
  public val samplingDurationNanos: Long,
) {
  public val metrics: List<RuntimeEventMetricSnapshot> = immutableSnapshotList(metrics)

  init {
    require(this.metrics.map { it.kind } == RuntimeEventKind.entries) {
      "metrics must contain every RuntimeEventKind exactly once in declaration order"
    }
    require(droppedObservationCount >= 0L)
    require(capturedAtNanos >= 0L)
    require(domainCount >= 0)
    require(activeSubscriptionCount >= 0)
    require(activeOperationCount >= 0)
    require(pendingRequestCount >= 0)
    require(resourceLeaseCount >= 0)
    require(samplingDurationNanos >= 0L)
  }
}
