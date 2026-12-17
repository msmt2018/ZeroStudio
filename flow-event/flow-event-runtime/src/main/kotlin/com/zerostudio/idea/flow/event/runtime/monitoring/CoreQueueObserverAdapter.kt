package com.zerostudio.idea.flow.event.runtime.monitoring

import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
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
  private val bus: InMemoryEventBus,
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
    var publishers = 0L
    for (scopeId in scopes) {
      val count = bus.activePublisherCount(scopeId).toLong()
      publishers = if (Long.MAX_VALUE - publishers < count) Long.MAX_VALUE else publishers + count
    }
    return CoreQueueSnapshot(
      sampledAtNanos = System.nanoTime().coerceAtLeast(0L),
      sampledScopeCount = scopes.size,
      activeUpstreamCollectors = bus.activeUpstreamCount,
      activePartitions = bus.activePartitionCount,
      retainedSequenceCounters = bus.retainedSequenceCount,
      activePublishers = publishers,
    )
  }

  public companion object {
    public const val DEFAULT_MAX_SCOPES: Int = 256
    public const val MAX_MAX_SCOPES: Int = 4_096
  }
}
