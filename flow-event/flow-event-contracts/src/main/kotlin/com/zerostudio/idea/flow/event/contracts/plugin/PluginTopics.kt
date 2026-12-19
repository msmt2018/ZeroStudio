package com.zerostudio.idea.flow.event.contracts.plugin

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Plugin facts carry stable IDs only, never plugin instances, class loaders, or credentials. */
public sealed interface PluginEvent : Event

/**
 * Stable typed topic definitions for the Plugin contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object PluginTopics {
  public val events: EventTopic<PluginEvent> =
    EventTopic.of<PluginEvent>("zerostudio.plugin.events", schemaVersion = ContractSchemaVersions.PLUGIN)
}
