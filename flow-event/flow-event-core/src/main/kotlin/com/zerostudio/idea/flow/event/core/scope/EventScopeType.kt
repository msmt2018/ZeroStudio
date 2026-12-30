package com.zerostudio.idea.flow.event.core.scope

/**
 * Semantic category of an event scope.
 *
 * These categories describe ownership boundaries; they do not imply automatic lifecycle
 * management. A runtime scope manager is responsible for closing child resources.
 */
public enum class EventScopeType {
  APPLICATION,
  ACTIVITY,
  WORKSPACE,
  PROJECT,
  DOCUMENT,
  EDITOR_INSTANCE,
  TERMINAL_SESSION,
  BUILD_TASK,
  DEBUG_SESSION,
  PLUGIN,
  LANGUAGE_SERVER,
  CUSTOM,
  ACCOUNT,
  WINDOW,
  SESSION,
  FILE,
}
