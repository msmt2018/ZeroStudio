package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.interaction.EditorInteractionEvent

/** Topic for instance-scoped, ephemeral interaction facts. */
public object EditorInteractionTopics {
  public val events: EventTopic<EditorInteractionEvent> =
    EventTopic.of("zerostudio.editor.interaction.events", schemaVersion = 1)
}
