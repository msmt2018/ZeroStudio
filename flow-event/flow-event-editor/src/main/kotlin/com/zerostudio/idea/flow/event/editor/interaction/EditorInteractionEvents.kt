package com.zerostudio.idea.flow.event.editor.interaction

import com.zerostudio.idea.flow.event.core.api.Event

/** Ephemeral interaction facts; latest view state remains owned by EditorSession StateFlow. */
public sealed interface EditorInteractionEvent : Event
