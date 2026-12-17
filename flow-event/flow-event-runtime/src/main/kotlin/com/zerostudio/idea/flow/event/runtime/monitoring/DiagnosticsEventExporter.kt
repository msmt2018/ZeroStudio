package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Diagnostics projection deliberately excludes trace entries because they may contain topic IDs.
 * It carries fixed-cardinality counters and the fixed latency histogram only.
 */
public class DiagnosticsEventSnapshot(
  metrics: List<RuntimeEventMetricSnapshot>,
  public val latency: EventLatencySnapshot,
  public val droppedObservationCount: Long,
  public val capturedAtNanos: Long,
) {
  public val metrics: List<RuntimeEventMetricSnapshot> = immutableSnapshotList(metrics)

  init {
    require(this.metrics.map { it.kind } == RuntimeEventKind.entries) {
      "metrics must contain every RuntimeEventKind exactly once in declaration order"
    }
    require(droppedObservationCount >= 0L)
    require(capturedAtNanos >= 0L)
  }
}

/** Sink boundary for a Diagnostics module or an application-owned diagnostics repository. */
public fun interface DiagnosticsEventSink {
  public suspend fun accept(snapshot: DiagnosticsEventSnapshot)
}

/**
 * Exports an allow-listed, payload-free projection of the Runtime monitor.
 *
 * The exporter does not serialize trace/topic/scope identifiers, Throwable data, event payloads,
 * or dynamic labels. Sink ownership and persistence remain outside Flow Event Runtime.
 */
public class DiagnosticsEventExporter(
  private val monitor: EventMonitor,
  private val sink: DiagnosticsEventSink,
) {
  public suspend fun export(): DiagnosticsEventSnapshot {
    val source = monitor.snapshot()
    val snapshot = DiagnosticsEventSnapshot(
      metrics = source.metrics,
      latency = source.latency,
      droppedObservationCount = source.droppedObservationCount,
      capturedAtNanos = System.nanoTime().coerceAtLeast(0L),
    )
    sink.accept(snapshot)
    return snapshot
  }
}
