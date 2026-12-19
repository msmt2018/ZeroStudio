package com.zerostudio.idea.flow.event.contracts.editor

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Coarse document facts; content deltas, Journal entries and revision gates belong to Editor. */
public sealed interface EditorEvent : Event

/**
 * Stable typed topic definitions for the Editor contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object EditorTopics {
  public val events: EventTopic<EditorEvent> =
    EventTopic.of<EditorEvent>("zerostudio.editor.events", schemaVersion = ContractSchemaVersions.EDITOR)
}
