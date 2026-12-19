package com.zerostudio.idea.flow.event.contracts.git

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Git facts use repository and operation IDs; remote URLs and credentials are excluded. */
public sealed interface GitEvent : Event

/**
 * Stable typed topic definitions for the Git contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object GitTopics {
  public val events: EventTopic<GitEvent> =
    EventTopic.of<GitEvent>("zerostudio.git.events", schemaVersion = ContractSchemaVersions.GIT)
}
