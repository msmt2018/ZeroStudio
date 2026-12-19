package com.zerostudio.idea.flow.event.contracts.collaboration

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Remote collaboration facts expose revisions and identities, not CRDT/OT implementation data. */
public sealed interface CollaborationEvent : Event

/**
 * Stable typed topic definitions for the Collaboration contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object CollaborationTopics {
  public val events: EventTopic<CollaborationEvent> =
    EventTopic.of<CollaborationEvent>("zerostudio.collaboration.events", schemaVersion = ContractSchemaVersions.COLLABORATION)
}
