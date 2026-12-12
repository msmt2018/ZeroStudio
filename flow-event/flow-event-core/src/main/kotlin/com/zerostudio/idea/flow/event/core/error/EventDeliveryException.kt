package com.zerostudio.idea.flow.event.core.error

/**
 * Exception representation of a failed event-handler delivery.
 *
 * This wrapper preserves the original handler exception as [cause] and exposes stable event
 * identity without retaining the event payload. It is intended for APIs that must surface a
 * delivery failure through an exception-based boundary; callers that support partial delivery
 * should prefer explicit result types instead.
 */
public class EventDeliveryException(
  public val failure: SubscriberFailure,
) : RuntimeException(
  "Event handler failed for topic '${failure.topicId}' " +
    "(eventId=${failure.eventId.value}, scopeId=${failure.scopeId.value})",
  failure.cause,
) {
  public val topicId: String
    get() = failure.topicId

  public val eventId: com.zerostudio.idea.flow.event.core.model.EventId
    get() = failure.eventId

  private companion object {
    private const val serialVersionUID: Long = 1L
  }
}
