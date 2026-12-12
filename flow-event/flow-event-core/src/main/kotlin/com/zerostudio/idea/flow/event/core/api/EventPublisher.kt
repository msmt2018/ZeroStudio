package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata

public interface EventPublisher {
  /**
   * Emits to the topic/scope broadcast stream.
   *
   * [DeliveryResult.Accepted] means the event was accepted by the in-process stream with the
   * reported subscriber count at admission time. It is not a consumer-processing acknowledgement.
   * The call suspends when the configured shared buffer is full.
   */
  public suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult

  /**
   * Attempts immediate admission without suspension. A rejection is explicit when the stream
   * cannot accept the event immediately or another publisher currently owns the partition.
   */
  public fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult
}
