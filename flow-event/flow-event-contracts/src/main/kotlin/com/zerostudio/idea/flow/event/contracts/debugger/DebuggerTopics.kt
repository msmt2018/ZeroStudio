package com.zerostudio.idea.flow.event.contracts.debugger

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Debugger and inspection facts; profiler samples are referenced in bounded batches. */
public sealed interface DebuggerEvent : Event

/**
 * Stable typed topic definitions for the Debugger / Profiler contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object DebuggerTopics {
  public val events: EventTopic<DebuggerEvent> =
    EventTopic.of<DebuggerEvent>("zerostudio.debugger.events", schemaVersion = ContractSchemaVersions.DEBUGGER)
}
