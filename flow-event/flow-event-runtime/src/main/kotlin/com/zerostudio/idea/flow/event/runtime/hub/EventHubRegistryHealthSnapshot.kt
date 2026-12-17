package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.runtime.monitoring.immutableSnapshotList

/**
 * Payload-free observation of an EventHubRegistry and its registered Hubs.
 *
 * The list is defensively copied. Nested resource counts are best-effort diagnostics only.
 */
public class EventHubRegistryHealthSnapshot internal constructor(
  public val state: EventHubRegistryState,
  hubs: List<HubHealthSnapshot>,
) {
  public val hubs: List<HubHealthSnapshot> = immutableSnapshotList(hubs)

  public val hubCount: Int
    get() = this.hubs.size

  public val domainCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::domainCount)

  public val inFlightPublishCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::inFlightPublishCount)

  public val activeSubscriptionCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::activeSubscriptionCount)

  public val activeOperationCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::activeOperationCount)

  public val pendingRequestCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::pendingRequestCount)

  public val resourceLeaseCount: Int
    get() = this.hubs.sumOf(HubHealthSnapshot::resourceLeaseCount)

  public val observerFailureCount: Long
    get() = this.hubs.sumOf(HubHealthSnapshot::observerFailureCount)
}
