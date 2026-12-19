package com.zerostudio.idea.flow.event.contracts.storage

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Storage facts report outcomes and references, never transaction contents or database handles. */
public sealed interface StorageEvent : Event

/**
 * Stable typed topic definitions for the Storage contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object StorageTopics {
  public val events: EventTopic<StorageEvent> =
    EventTopic.of<StorageEvent>("zerostudio.storage.events", schemaVersion = ContractSchemaVersions.STORAGE)
}
