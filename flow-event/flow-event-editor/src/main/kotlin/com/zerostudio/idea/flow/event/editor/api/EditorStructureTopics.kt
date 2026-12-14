package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.structure.EditorStructureEvent

public object EditorStructureTopics {
  public val events: EventTopic<EditorStructureEvent> =
    EventTopic.of("zerostudio.editor.structure.events", schemaVersion = 1)
}
