package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.model.requireIdentifier
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher

/**
 * One typed value to be installed in a [SubscriptionRegistry] routing snapshot.
 *
 * The value is owned by the registry until its registration lease is closed. Callers should avoid
 * storing Activity, View, Context, credentials, or other lifecycle-bound objects here.
 */
public data class SubscriptionSpec<T : Any>(
  public val topicId: String,
  public val scope: EventScope,
  public val mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
  public val value: T,
) {
  init {
    requireIdentifier(topicId, "topicId")
  }
}
