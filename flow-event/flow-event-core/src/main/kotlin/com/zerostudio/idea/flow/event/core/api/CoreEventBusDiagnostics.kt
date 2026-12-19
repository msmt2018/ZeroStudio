package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.model.ScopeId

/**
 * Payload-free, aggregate diagnostic counters exposed by a Core event-bus implementation.
 *
 * These counters are sampled independently and are not an atomic admission snapshot, queue-depth
 * measurement, delivery acknowledgement, synchronization primitive, or authorization signal.
 */
public data class CoreEventBusSnapshot(
  public val activeUpstreamCollectors: Int,
  public val activePartitions: Int,
  public val retainedSequenceCounters: Int,
  public val activePublishers: Long,
  public val backpressureRejections: Long = 0L,
  public val backpressureTimeouts: Long = 0L,
  public val droppedEvents: Long = 0L,
) {
  /** Explicit name for the in-flight publisher lease count. */
  public val activeScopePublisherLeases: Long
    get() = activePublishers
  init {
    require(activeUpstreamCollectors >= 0)
    require(activePartitions >= 0)
    require(retainedSequenceCounters >= 0)
    require(activePublishers >= 0L)
    require(backpressureRejections >= 0L)
    require(backpressureTimeouts >= 0L)
    require(droppedEvents >= 0L)
  }
}

/**
 * Optional diagnostic capability implemented by Core event-bus backends.
 *
 * Scope IDs are input-only aggregation keys. Implementations must not retain or return them.
 * Backends that cannot provide these counters should not implement this capability.
 */
public interface CoreEventBusDiagnostics {
  public fun snapshot(scopeIds: Collection<ScopeId>): CoreEventBusSnapshot

  public companion object {
    /** Hard bound for caller-supplied scope identities used during one diagnostic read. */
    public const val MAX_SCOPE_IDS: Int = 4_096
  }
}
