package com.zerostudio.idea.flow.event.contracts.preview

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Preview and design facts use stable IDs and never retain renderer or WebView objects. */
public sealed interface PreviewEvent : Event

/**
 * Stable typed topic definitions for the Preview / Design contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object PreviewTopics {
  public val events: EventTopic<PreviewEvent> =
    EventTopic.of<PreviewEvent>("zerostudio.preview.events", schemaVersion = ContractSchemaVersions.PREVIEW)
}
