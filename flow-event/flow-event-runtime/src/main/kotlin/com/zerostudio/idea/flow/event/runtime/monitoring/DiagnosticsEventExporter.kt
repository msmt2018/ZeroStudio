package com.zerostudio.idea.flow.event.runtime.monitoring

import com.zerostudio.idea.flow.event.runtime.hub.HubHealthSnapshot

/** Sink boundary for a Diagnostics module or an application-owned diagnostics repository. */
public fun interface DiagnosticsEventSink {
  public suspend fun accept(snapshot: DiagnosticsEventSnapshot)
}

/**
 * Exports an allow-listed, payload-free projection of Runtime and Core diagnostics.
 *
 * Export is serialized with consent changes by [DiagnosticsExportConsent]. If consent is absent,
 * the monitor is unavailable, or consent is revoked before the sink write, no snapshot is retained.
 * The sink owns its own retention policy; this exporter performs no I/O itself.
 */
public class DiagnosticsEventExporter(
  private val monitor: DiagnosticsEventSnapshotProvider,
  private val sink: DiagnosticsEventSink,
  private val consent: DiagnosticsExportConsent,
) {
  public suspend fun export(
    hub: HubHealthSnapshot,
    coreQueue: CoreQueueSnapshot? = null,
    samplingDurationNanos: Long = 0L,
  ): DiagnosticsEventSnapshot? = consent.withGrantedConsent {
    val source = monitor.snapshot() ?: return@withGrantedConsent null
    val snapshot = DiagnosticsEventSnapshot(
      metrics = source.metrics,
      latency = source.latency,
      droppedObservationCount = source.droppedObservationCount,
      capturedAtNanos = System.nanoTime().coerceAtLeast(0L),
      hubState = hub.state,
      domainCount = hub.domainCount,
      activeSubscriptionCount = hub.activeSubscriptionCount,
      activeOperationCount = hub.activeOperationCount,
      pendingRequestCount = hub.pendingRequestCount,
      resourceLeaseCount = hub.resourceLeaseCount,
      coreQueue = coreQueue,
      samplingDurationNanos = samplingDurationNanos,
    )
    sink.accept(snapshot)
    snapshot
  }
}
