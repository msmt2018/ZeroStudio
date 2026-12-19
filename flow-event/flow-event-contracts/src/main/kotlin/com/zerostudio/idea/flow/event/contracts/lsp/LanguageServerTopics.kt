package com.zerostudio.idea.flow.event.contracts.lsp

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** LSP coordination facts correlate requests to document revisions without carrying source text. */
public sealed interface LanguageServerEvent : Event

/**
 * Stable typed topic definitions for the Language Server contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object LanguageServerTopics {
  public val events: EventTopic<LanguageServerEvent> =
    EventTopic.of<LanguageServerEvent>("zerostudio.language-server.events", schemaVersion = ContractSchemaVersions.LANGUAGE_SERVER)
}
