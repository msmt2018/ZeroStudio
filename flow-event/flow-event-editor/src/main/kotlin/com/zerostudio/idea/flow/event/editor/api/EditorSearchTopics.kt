package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.search.EditorSearchEvent

public object EditorSearchTopics {
  public val events: EventTopic<EditorSearchEvent> =
    EventTopic.of("zerostudio.editor.search.events", schemaVersion = 1)
}
