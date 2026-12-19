package com.zerostudio.idea.flow.event.contracts.network

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Network facts use opaque service IDs; URLs, headers and credentials are excluded. */
public sealed interface NetworkEvent : Event

/**
 * Stable typed topic definitions for the Network contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object NetworkTopics {
  public val events: EventTopic<NetworkEvent> =
    EventTopic.of<NetworkEvent>("zerostudio.network.events", schemaVersion = ContractSchemaVersions.NETWORK)
}
