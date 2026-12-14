package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.lifecycle.EditorDocumentLifecycleEvent

/** Document-scoped lifecycle facts, separate from high-frequency content and view streams. */
public object EditorDocumentLifecycleTopics {
  public val events: EventTopic<EditorDocumentLifecycleEvent> =
    EventTopic.of("zerostudio.editor.document.lifecycle", schemaVersion = 1)
}
