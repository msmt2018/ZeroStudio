package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.save.EditorSaveEvent

public object EditorPersistenceTopics {
  public val saveEvents: EventTopic<EditorSaveEvent> =
    EventTopic.of("zerostudio.editor.persistence.save", schemaVersion = 1)
}
