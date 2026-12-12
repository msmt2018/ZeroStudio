package com.zerostudio.idea.flow.event.core.scope

/**
 * Allocation-free matching between an event's owning scope and a subscriber's scope.
 *
 * Exact matching is the default and is the safest choice for project/document isolation.
 * Descendant matching is opt-in and lets an owner observe events emitted by its child scopes.
 */
public object EventScopeMatcher {
  public enum class Mode {
    /** Only events emitted in the exact same scope are visible. */
    EXACT,

    /** Events from the requested scope and any of its descendants are visible. */
    SELF_AND_DESCENDANTS,
  }

  /**
   * Returns whether [eventScope] is visible to a subscriber bound to [subscriptionScope].
   *
   * Matching compares stable identifiers, never display names or string prefixes. The
   * descendant walk performs no allocations and is bounded by the actual scope depth.
   */
  @JvmStatic
  public fun matches(
    eventScope: EventScope,
    subscriptionScope: EventScope,
    mode: Mode = Mode.EXACT,
  ): Boolean {
    if (eventScope.id == subscriptionScope.id) return true
    if (mode == Mode.EXACT) return false

    var ancestor = eventScope.parent
    while (ancestor != null) {
      if (ancestor.id == subscriptionScope.id) return true
      ancestor = ancestor.parent
    }
    return false
  }
}
