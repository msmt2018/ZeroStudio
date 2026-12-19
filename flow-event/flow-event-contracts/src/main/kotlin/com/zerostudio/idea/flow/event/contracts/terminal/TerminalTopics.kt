package com.zerostudio.idea.flow.event.contracts.terminal

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Terminal lifecycle facts and output references; raw command text and output are not payloads. */
public sealed interface TerminalEvent : Event

/**
 * Stable typed topic definitions for the Terminal / PTY contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object TerminalTopics {
  public val events: EventTopic<TerminalEvent> =
    EventTopic.of<TerminalEvent>("zerostudio.terminal.events", schemaVersion = ContractSchemaVersions.TERMINAL)
}
