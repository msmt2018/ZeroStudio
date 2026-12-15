package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Stable typed topics owned by the Editor incremental protocol. */
public object EditorEventTopics {
  public val documentChanges: EventTopic<DocumentChange> =
    EventTopic.of("zerostudio.editor.document.change", schemaVersion = 1)
}
