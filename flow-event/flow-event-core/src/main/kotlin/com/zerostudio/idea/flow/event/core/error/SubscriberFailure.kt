package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.model.EventEnvelope

/** Failure at one subscriber boundary, independent of publication and other subscribers. */
public data class SubscriberFailure(
  public val subscriptionName: String,
  public val envelope: EventEnvelope<*>,
  public val cause: Throwable,
) {
  init {
    require(subscriptionName.isNotBlank()) { "subscriptionName must not be blank" }
  }
}

public enum class SubscriberFailureAction {
  /** Continue collecting subsequent events after the failure has been reported. */
  CONTINUE,
  /** End only the failing subscription. */
  CANCEL_SUBSCRIPTION,
  /** Fail this subscription with EventDeliveryException. */
  PROPAGATE,
}
