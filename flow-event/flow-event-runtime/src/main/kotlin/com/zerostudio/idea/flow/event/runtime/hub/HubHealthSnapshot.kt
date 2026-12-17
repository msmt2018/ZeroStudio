package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.runtime.domain.DomainHealthSnapshot
import com.zerostudio.idea.flow.event.runtime.monitoring.EventMonitorSnapshot
import com.zerostudio.idea.flow.event.runtime.monitoring.immutableSnapshotList

/**
 * Payload-free observation of a Hub and its currently registered Domains.
 *
 * The domain list is defensively copied. Aggregated counts are diagnostic samples, not
 * transactional snapshots and must not be used to coordinate lifecycle operations.
 */
public class HubHealthSnapshot internal constructor(
  public val state: HubState,
  domains: List<DomainHealthSnapshot>,
  public val monitor: EventMonitorSnapshot? = null,
  public val observerFailureCount: Long = 0L,
) {
  public val domains: List<DomainHealthSnapshot> = immutableSnapshotList(domains)

  public val domainCount: Int
    get() = this.domains.size

  public val inFlightPublishCount: Int
    get() = this.domains.sumOf(DomainHealthSnapshot::inFlightPublishCount)

  public val activeSubscriptionCount: Int
    get() = this.domains.sumOf(DomainHealthSnapshot::activeSubscriptionCount)

  public val activeOperationCount: Int
    get() = this.domains.sumOf(DomainHealthSnapshot::activeOperationCount)

  public val pendingRequestCount: Int
    get() = this.domains.sumOf(DomainHealthSnapshot::pendingRequestCount)

  public val resourceLeaseCount: Int
    get() = this.domains.sumOf(DomainHealthSnapshot::resourceLeaseCount)

  init {
    require(observerFailureCount >= 0L) { "observerFailureCount must be non-negative" }
  }
}
