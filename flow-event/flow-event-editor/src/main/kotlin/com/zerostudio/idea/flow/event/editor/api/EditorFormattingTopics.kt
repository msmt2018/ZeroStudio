package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.formatting.EditorFormattingEvent

public object EditorFormattingTopics {
  public val events: EventTopic<EditorFormattingEvent> =
    EventTopic.of("zerostudio.editor.formatting.events", schemaVersion = 1)
}
