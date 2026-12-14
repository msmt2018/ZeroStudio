package com.zerostudio.idea.flow.event.editor.rendering

import com.zerostudio.idea.flow.event.core.api.Event

/** Versioned layout/render facts; these events never carry full document text. */
public sealed interface EditorVisualEvent : Event
