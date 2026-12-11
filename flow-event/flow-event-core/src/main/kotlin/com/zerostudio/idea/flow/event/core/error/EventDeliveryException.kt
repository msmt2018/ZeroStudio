package com.zerostudio.idea.flow.event.core.error

/** Wraps an unhandled subscriber callback failure with the subscriber identity. */
public class EventDeliveryException(
  public val subscriptionName: String,
  cause: Throwable,
) : RuntimeException("Event subscriber '$' failed".replace("$", subscriptionName), cause) {
  init {
    require(subscriptionName.isNotBlank()) { "subscriptionName must not be blank" }
  }
}
