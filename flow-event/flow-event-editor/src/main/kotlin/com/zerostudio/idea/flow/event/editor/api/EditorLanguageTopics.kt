package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.language.EditorLanguageEvent

public object EditorLanguageTopics {
  public val events: EventTopic<EditorLanguageEvent> =
    EventTopic.of("zerostudio.editor.language.events", schemaVersion = 1)
}
