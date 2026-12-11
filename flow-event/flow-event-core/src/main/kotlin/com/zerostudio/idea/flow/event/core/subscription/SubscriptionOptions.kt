package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.dispatch.EventDispatcher
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatchers
import com.zerostudio.idea.flow.event.core.error.EventErrorHandler

/** Immutable per-subscriber execution and failure policy. */
public data class SubscriptionOptions(
  public val name: String,
  public val dispatcher: EventDispatcher = EventDispatchers.Inherit,
  public val errorHandler: EventErrorHandler = EventErrorHandler.Propagate,
) {
  init {
    require(name.isNotBlank()) { "Subscription name must not be blank" }
  }
}
