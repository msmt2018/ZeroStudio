package com.zerostudio.idea.flow.event.core.scope

/**
 * Immutable node in the event-scope ownership hierarchy.
 *
 * Parent links are explicit and immutable. They allow subscribers to opt into receiving events
 * from descendant scopes without introducing global string-prefix matching or allocating a
 * flattened path for every event. Scope identifiers must be unique along one ancestry chain.
 *
 * Constructing a scope is an infrequent lifecycle operation; matching is allocation-free and
 * walks only the parent chain.
 */
public class EventScope(
  public val id: EventScopeId,
  public val type: EventScopeType,
  public val parent: EventScope? = null,
) {
  init {
    var ancestor = parent
    while (ancestor != null) {
      require(ancestor.id != id) {
        "Scope id '${id.value}' is already present in the parent hierarchy"
      }
      ancestor = ancestor.parent
    }
  }

  override fun toString(): String =
    "EventScope(id=${id.value}, type=$type, parentId=${parent?.id?.value})"
}
