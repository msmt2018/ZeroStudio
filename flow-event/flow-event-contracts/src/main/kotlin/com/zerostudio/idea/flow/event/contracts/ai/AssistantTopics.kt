package com.zerostudio.idea.flow.event.contracts.ai

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** AI lifecycle metadata only; prompts, completions, tokens and private context are excluded. */
public sealed interface AssistantEvent : Event

/**
 * Stable typed topic definitions for the AI Assistant contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object AssistantTopics {
  public val events: EventTopic<AssistantEvent> =
    EventTopic.of<AssistantEvent>("zerostudio.assistant.events", schemaVersion = ContractSchemaVersions.ASSISTANT)
}
