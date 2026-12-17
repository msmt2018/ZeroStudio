package com.zerostudio.idea.flow.event.runtime.monitoring

import com.zerostudio.idea.flow.event.core.api.CoreEventBusDiagnostics
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.util.Collections

/**
 * Payload-free aggregate of Core queue and partition lifecycle counters.
 *
 * Counts are sampled independently and are diagnostic only. They are not an atomic admission
 * snapshot, delivery acknowledgement, or authorization signal.
 */
public data class CoreQueueSnapshot(
  public val sampledAtNanos: Long,
  public val sampledScopeCount: Int,
  public val activeUpstreamCollectors: Int,
  public val activePartitions: Int,
  public val retainedSequenceCounters: Int,
  public val activePublishers: Long,
) {
  init {
    require(sampledAtNanos >= 0L)
    require(sampledScopeCount >= 0)
    require(activeUpstreamCollectors >= 0)
    require(activePartitions >= 0)
    require(retainedSequenceCounters >= 0)
    require(activePublishers >= 0L)
  }
}

/**
 * Reads Core's existing bounded-bus counters without adding labels or retaining event payloads.
 *
 * Scope IDs are supplied by the owning Runtime because Core intentionally exposes publisher counts
 * per scope. The adapter stores a bounded immutable copy and exports only aggregate totals.
 */
public class CoreQueueObserverAdapter(
  private val bus: CoreEventBusDiagnostics,
  scopes: Collection<ScopeId>,
  maxScopes: Int = DEFAULT_MAX_SCOPES,
) {
  private val scopes: List<ScopeId>

  init {
    require(maxScopes in 1..MAX_MAX_SCOPES) {
      "maxScopes must be between 1 and $MAX_MAX_SCOPES"
    }
    require(scopes.size <= maxScopes) {
      "scope count exceeds the configured diagnostic bound"
    }
    require(scopes.toSet().size == scopes.size) { "scope IDs must be unique" }
    this.scopes = Collections.unmodifiableList(ArrayList(scopes))
  }

  public fun snapshot(): CoreQueueSnapshot {
    val core = bus.snapshot(scopes)
    return CoreQueueSnapshot(
      sampledAtNanos = System.nanoTime().coerceAtLeast(0L),
      sampledScopeCount = scopes.size,
      activeUpstreamCollectors = core.activeUpstreamCollectors,
      activePartitions = core.activePartitions,
      retainedSequenceCounters = core.retainedSequenceCounters,
      activePublishers = core.activePublishers,
    )
  }

  public companion object {
    public const val DEFAULT_MAX_SCOPES: Int = 256
    public const val MAX_MAX_SCOPES: Int = CoreEventBusDiagnostics.MAX_SCOPE_IDS
  }
}
