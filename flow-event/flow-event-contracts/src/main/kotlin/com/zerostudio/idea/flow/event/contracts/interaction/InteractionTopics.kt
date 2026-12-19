package com.zerostudio.idea.flow.event.contracts.interaction

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Cross-module IDE interaction facts; local widget callbacks remain local. */
public sealed interface InteractionEvent : Event

/**
 * Stable typed topic definitions for the IDE Interaction contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object InteractionTopics {
  public val events: EventTopic<InteractionEvent> =
    EventTopic.of<InteractionEvent>("zerostudio.interaction.events", schemaVersion = ContractSchemaVersions.INTERACTION)
}
