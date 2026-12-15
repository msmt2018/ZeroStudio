package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.intelligence.EditorIntelligenceEvent

public object EditorIntelligenceTopics {
  public val events: EventTopic<EditorIntelligenceEvent> =
    EventTopic.of("zerostudio.editor.intelligence.events", schemaVersion = 1)
}
