package com.zerostudio.idea.flow.event.runtime.domain

import com.zerostudio.idea.flow.event.core.scope.EventScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScopeType

/**
 * Payload-free, best-effort observation of one Domain's owned runtime resources.
 *
 * Counts are sampled independently. They are suitable for diagnostics and health reporting,
 * but must never be used for synchronization, admission control, or correctness decisions.
 */
public data class DomainHealthSnapshot(
  public val scopeId: EventScopeId,
  public val scopeType: EventScopeType,
  public val state: DomainState,
  public val inFlightPublishCount: Int,
  public val activeSubscriptionCount: Int,
  public val activeOperationCount: Int,
  public val pendingRequestCount: Int,
  public val resourceLeaseCount: Int,
) {
  init {
    require(inFlightPublishCount >= 0)
    require(activeSubscriptionCount >= 0)
    require(activeOperationCount >= 0)
    require(pendingRequestCount >= 0)
    require(resourceLeaseCount >= 0)
  }
}
