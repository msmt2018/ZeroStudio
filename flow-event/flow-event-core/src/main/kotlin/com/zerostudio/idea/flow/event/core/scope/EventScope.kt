package com.zerostudio.idea.flow.event.core.scope

/** Immutable event-scope node. It stores stable IDs, never live Android or domain objects. */
public data class EventScope(
  public val id: EventScopeId,
  public val type: EventScopeType,
  public val parentId: EventScopeId? = null,
) {
  init {
    require(parentId != id) { "An event scope cannot be its own parent" }
    require((type == EventScopeType.APPLICATION) == (parentId == null)) {
      "Only APPLICATION scopes may be roots, and APPLICATION scopes must not have a parent"
    }
  }
}
