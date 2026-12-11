package com.zerostudio.idea.flow.event.core.scope

import com.zerostudio.idea.flow.event.core.model.ScopeId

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
    public fun sameOrDescendant(parentOf: (ScopeId) -> ScopeId?): EventScopeMatcher =
      EventScopeMatcher { event, subscription ->
        if (event.id == subscription.id) {
          true
        } else {
          val visited = HashSet<ScopeId>()
          var cursor: ScopeId? = event.parentId
          var matched = false
          while (cursor != null && visited.add(cursor)) {
            if (cursor == subscription.id) {
              matched = true
              break
            }
            cursor = parentOf(cursor)
          }
          matched
        }
      }
  }
}
