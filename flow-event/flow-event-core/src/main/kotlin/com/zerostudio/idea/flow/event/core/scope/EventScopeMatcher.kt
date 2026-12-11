package com.zerostudio.idea.flow.event.core.scope


/** Explicit visibility rule between an event's owning scope and a subscriber scope. */
public fun interface EventScopeMatcher {
  public fun matches(eventScope: EventScope, subscriptionScope: EventScope): Boolean

  public companion object {
    public val Exact: EventScopeMatcher = EventScopeMatcher { event, subscription ->
      event.id == subscription.id
    }

    /**
     * Matches the subscription scope and its descendants. [parentOf] resolves immediate parent
     * IDs; unknown parents terminate the walk, and cycles are treated as non-matches.
     */
    public fun sameOrDescendant(parentOf: (EventScopeId) -> ScopeId?): EventScopeMatcher =
      EventScopeMatcher { event, subscription ->
        event.id == subscription.id ||
          hasAncestor(event.parentId, subscription.id, parentOf)
      }
  }
}

private fun hasAncestor(
  initialParentId: ScopeId?,
  targetId: ScopeId,
  parentOf: (ScopeId) -> ScopeId?,
): Boolean {
  val visited = HashSet<ScopeId>()
  var cursor = initialParentId
  while (cursor != null && visited.add(cursor)) {
    if (cursor == targetId) return true
    cursor = parentOf(cursor)
  }
  return false
}
