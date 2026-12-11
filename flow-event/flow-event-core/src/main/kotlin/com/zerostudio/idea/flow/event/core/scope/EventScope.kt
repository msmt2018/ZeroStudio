package com.zerostudio.idea.flow.event.core.scope

import com.zerostudio.idea.flow.event.core.model.ScopeId

/** Immutable event-scope node. It stores stable IDs, never live Android or domain objects. */
public data class EventScope(
  public val id: ScopeId,
  public val type: EventScopeType,
  public val parentId: ScopeId? = null,
) {
  init {
    require(parentId != id) { "An event scope cannot be its own parent" }
    require((type == EventScopeType.APPLICATION) == (parentId == null)) {
      "Only APPLICATION scopes may be roots, and APPLICATION scopes must not have a parent"
    }
  }
}

public enum class EventScopeType {
  APPLICATION, WORKSPACE, PROJECT, DOCUMENT, EDITOR_INSTANCE,
  TERMINAL_SESSION, BUILD_TASK, DEBUG_SESSION, PLUGIN, LANGUAGE_SERVER,
}
