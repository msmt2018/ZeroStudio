package com.zerostudio.idea.flow.event.contracts.workspace

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Workspace, file, watcher and tree facts. File contents and platform File objects are excluded. */
public sealed interface WorkspaceEvent : Event

/**
 * Stable typed topic definitions for the Workspace / File contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object WorkspaceTopics {
  public val events: EventTopic<WorkspaceEvent> =
    EventTopic.of<WorkspaceEvent>("zerostudio.workspace.events", schemaVersion = ContractSchemaVersions.WORKSPACE)
}
