package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.file.EditorFileEvent

public object EditorFileTopics {
  public val events: EventTopic<EditorFileEvent> =
    EventTopic.of("zerostudio.editor.file.events", schemaVersion = 1)
}
