package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.rendering.EditorVisualEvent

/** Typed layout/render topic; payloads are revision-tagged and never contain document text. */
public object EditorRenderTopics {
  public val events: EventTopic<EditorVisualEvent> =
    EventTopic.of("zerostudio.editor.render.events", schemaVersion = 1)
}
