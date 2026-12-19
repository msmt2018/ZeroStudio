package com.zerostudio.idea.flow.event.contracts.project

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Project, module, build and task facts; logs remain on dedicated bounded streams. */
public sealed interface ProjectBuildEvent : Event

/**
 * Stable typed topic definitions for the Project / Build contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object ProjectBuildTopics {
  public val events: EventTopic<ProjectBuildEvent> =
    EventTopic.of<ProjectBuildEvent>("zerostudio.project-build.events", schemaVersion = ContractSchemaVersions.PROJECT_BUILD)
}
