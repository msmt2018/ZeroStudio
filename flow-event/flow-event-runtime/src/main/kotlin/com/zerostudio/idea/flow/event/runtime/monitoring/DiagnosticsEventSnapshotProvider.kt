package com.zerostudio.idea.flow.event.runtime.monitoring

/** Supplies an immutable monitor snapshot only while the owning diagnostics policy permits it. */
public fun interface DiagnosticsEventSnapshotProvider {
  public fun snapshot(): EventMonitorSnapshot?
}
