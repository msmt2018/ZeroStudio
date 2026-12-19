package com.zerostudio.idea.flow.event.contracts.security

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Security facts contain safe identifiers and reason codes only, never secrets or raw PII. */
public sealed interface SecurityEvent : Event

/**
 * Stable typed topic definitions for the Security / Notification contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object SecurityTopics {
  public val events: EventTopic<SecurityEvent> =
    EventTopic.of<SecurityEvent>("zerostudio.security.events", schemaVersion = ContractSchemaVersions.SECURITY)
}
