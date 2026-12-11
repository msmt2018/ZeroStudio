package com.zerostudio.idea.flow.event.core.delivery

/** Acceptance result only; it never claims that downstream handlers completed processing. */
public sealed interface DeliveryResult {
  public data class Accepted(public val subscriberCount: Int) : DeliveryResult {
    init { require(subscriberCount >= 0) }
  }
  public data object NoSubscribers : DeliveryResult
  public data class Rejected(public val reason: RejectionReason) : DeliveryResult
}

public enum class RejectionReason {
  CLOSED,
  BUFFER_FULL,
  PUBLISH_IN_PROGRESS,
  INVALID_SCOPE,
}
