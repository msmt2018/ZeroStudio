package com.zerostudio.idea.flow.event.contracts.lifecycle

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Platform-neutral lifecycle facts; Android lifecycle objects are never retained in payloads. */
public sealed interface LifecycleEvent : Event

/**
 * Stable typed topic definitions for the Application / Lifecycle contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object LifecycleTopics {
  public val events: EventTopic<LifecycleEvent> =
    EventTopic.of<LifecycleEvent>("zerostudio.lifecycle.events", schemaVersion = ContractSchemaVersions.LIFECYCLE)
}
