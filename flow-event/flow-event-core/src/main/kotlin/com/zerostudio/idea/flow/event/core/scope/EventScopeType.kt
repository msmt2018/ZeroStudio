package com.zerostudio.idea.flow.event.core.scope

/** Stable categories used to define the IDE event-scope hierarchy. */
public enum class EventScopeType {
  APPLICATION,
  WORKSPACE,
  PROJECT,
  DOCUMENT,
  EDITOR_INSTANCE,
  TERMINAL_SESSION,
  BUILD_TASK,
  DEBUG_SESSION,
  PLUGIN,
  LANGUAGE_SERVER,
}
