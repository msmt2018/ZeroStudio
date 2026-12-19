package com.zerostudio.idea.flow.event.contracts.search

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Search and index facts reference bounded result pages instead of embedding result sets. */
public sealed interface SearchEvent : Event

/**
 * Stable typed topic definitions for the Search / Index contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object SearchTopics {
  public val events: EventTopic<SearchEvent> =
    EventTopic.of<SearchEvent>("zerostudio.search.events", schemaVersion = ContractSchemaVersions.SEARCH)
}
