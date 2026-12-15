package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.history.EditorHistoryEvent

public object EditorHistoryTopics {
  public val events: EventTopic<EditorHistoryEvent> =
    EventTopic.of("zerostudio.editor.history.events", schemaVersion = 1)
}
