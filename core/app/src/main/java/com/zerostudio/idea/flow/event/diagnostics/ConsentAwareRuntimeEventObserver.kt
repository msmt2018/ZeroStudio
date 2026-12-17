package com.zerostudio.idea.flow.event.diagnostics

import com.zerostudio.idea.flow.event.runtime.monitoring.DiagnosticsEventSnapshotProvider
import com.zerostudio.idea.flow.event.runtime.monitoring.DiagnosticsExportConsent
import com.zerostudio.idea.flow.event.runtime.monitoring.EventMonitor
import com.zerostudio.idea.flow.event.runtime.monitoring.EventMonitorSnapshot
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObservation
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObserver
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Creates no monitor and retains no observation until explicit export consent is granted.
 *
 * Revocation closes and detaches the current monitor under the same owner lock. Topic identifiers
 * may exist only in the consented in-memory trace ring; the Diagnostics exporter never projects
 * that trace into retained snapshots.
 */
@Singleton
public class ConsentAwareRuntimeEventObserver @Inject constructor(
  private val consent: DiagnosticsExportConsent,
) : RuntimeEventObserver, DiagnosticsEventSnapshotProvider {
  private val lock = Any()
  private var monitor: EventMonitor? = null

  override fun onObservation(observation: RuntimeEventObservation) {
    synchronized(lock) {
      if (!consent.isGranted()) {
        clearLocked()
        return
      }
      val active = monitor ?: EventMonitor().also { monitor = it }
      active.onObservation(observation)
    }
  }

  override fun snapshot(): EventMonitorSnapshot? = synchronized(lock) {
    if (!consent.isGranted()) {
      clearLocked()
      null
    } else {
      monitor?.snapshot()
    }
  }

  /** Drops all in-memory trace and metric state immediately after consent revocation. */
  public fun clear() {
    synchronized(lock) { clearLocked() }
  }

  override fun close() {
    clear()
  }

  private fun clearLocked() {
    monitor?.close()
    monitor = null
  }
}
