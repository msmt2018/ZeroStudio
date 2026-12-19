package com.zerostudio.idea.flow.event.contracts.settings

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Settings facts identify a key and revision, never an untyped or potentially secret value. */
public sealed interface SettingsEvent : Event

/**
 * Stable typed topic definitions for the Settings contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object SettingsTopics {
  public val events: EventTopic<SettingsEvent> =
    EventTopic.of<SettingsEvent>("zerostudio.settings.events", schemaVersion = ContractSchemaVersions.SETTINGS)
}
