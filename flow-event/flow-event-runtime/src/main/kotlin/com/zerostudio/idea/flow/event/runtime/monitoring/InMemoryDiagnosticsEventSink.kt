package com.zerostudio.idea.flow.event.runtime.monitoring

import java.util.ArrayDeque

/**
 * Bounded process-local diagnostics retention.
 *
 * The sink never writes files, databases, logs or network requests. Retention is bounded by both
 * snapshot count and monotonic age; callers must clear it when consent is revoked.
 */
public class InMemoryDiagnosticsEventSink(
  private val policy: DiagnosticsRetentionPolicy = DiagnosticsRetentionPolicy(),
) : DiagnosticsEventSink {
  private val lock = Any()
  private val entries = ArrayDeque<DiagnosticsEventSnapshot>()

  override suspend fun accept(snapshot: DiagnosticsEventSnapshot) {
    synchronized(lock) {
      pruneLocked(snapshot.capturedAtNanos)
      entries.addLast(snapshot)
      while (entries.size > policy.maxSnapshots) entries.removeFirst()
    }
  }

  /** Returns a defensive immutable view and prunes entries outside the configured age window. */
  public fun snapshots(nowNanos: Long = System.nanoTime().coerceAtLeast(0L)): List<DiagnosticsEventSnapshot> {
    require(nowNanos >= 0L) { "nowNanos must be non-negative" }
    return synchronized(lock) {
      pruneLocked(nowNanos)
      immutableSnapshotList(entries.toList())
    }
  }

  /** Removes every retained snapshot; used when export consent is revoked. */
  public fun clear() {
    synchronized(lock) { entries.clear() }
  }

  public val size: Int
    get() = synchronized(lock) { entries.size }

  private fun pruneLocked(nowNanos: Long) {
    val cutoff = (nowNanos - policy.maxAgeNanos).coerceAtLeast(0L)
    while (entries.isNotEmpty() && entries.peekFirst().capturedAtNanos < cutoff) {
      entries.removeFirst()
    }
  }
}
