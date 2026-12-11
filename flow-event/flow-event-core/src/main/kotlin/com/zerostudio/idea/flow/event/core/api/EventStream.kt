package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow

/**
 * A typed, scope-bound view over an event publisher and subscriber.
 *
 * The stream pins both the topic and scope so call sites cannot accidentally publish to one
 * project/document while collecting from another. The underlying delivery and buffering contract
 * remains owned by the publisher implementation.
 *
 * A stream is a lightweight immutable facade. Creating it does not allocate a delivery partition;
 * the subscriber implementation controls partition lifetime when [events] is collected.
 */
public interface EventStream<T : Event> {
  public val topic: EventTopic<T>

  public val scopeId: ScopeId

  /** Returns a cold flow; the underlying subscription is active only during collection. */
  public fun events(): Flow<EventEnvelope<T>>

  /**
   * Publishes into this stream's exact topic/scope partition.
   *
   * [metadata] must carry the scope pinned by this stream. [DeliveryResult.Accepted] describes
   * admission only, not completion of downstream processing.
   */
  public suspend fun publish(event: T, metadata: EventMetadata): DeliveryResult

  /** Attempts immediate admission into this stream's exact topic/scope partition. */
  public fun tryPublish(event: T, metadata: EventMetadata): DeliveryResult
}

/**
 * Binds a publisher and subscriber to one immutable topic/scope pair.
 *
 * The publisher and subscriber may be the same implementation (as with [InMemoryEventBus]) or
 * separate adapters backed by the same logical transport.
 */
public fun <T : Event> EventPublisher.asEventStream(
  topic: EventTopic<T>,
  scopeId: ScopeId,
  subscriber: EventSubscriber,
): EventStream<T> = BoundEventStream(this, subscriber, topic, scopeId)

private class BoundEventStream<T : Event>(
  private val publisher: EventPublisher,
  private val subscriber: EventSubscriber,
  override val topic: EventTopic<T>,
  override val scopeId: ScopeId,
) : EventStream<T> {
  override fun events(): Flow<EventEnvelope<T>> = subscriber.events(topic, scopeId)

  override suspend fun publish(event: T, metadata: EventMetadata): DeliveryResult {
    require(metadata.scopeId == scopeId) {
      "Event metadata scope '" + metadata.scopeId + "' does not match stream scope '" + scopeId + "'"
    }
    return publisher.publish(topic, event, metadata)
  }

  override fun tryPublish(event: T, metadata: EventMetadata): DeliveryResult {
    require(metadata.scopeId == scopeId) {
      "Event metadata scope '" + metadata.scopeId + "' does not match stream scope '" + scopeId + "'"
    }
    return publisher.tryPublish(topic, event, metadata)
  }
}
