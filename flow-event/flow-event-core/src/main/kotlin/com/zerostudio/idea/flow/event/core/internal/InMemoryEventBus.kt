package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.map
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-process typed broadcast implementation partitioned by topic and scope.
 *
 * Collectors in one scope share a buffer. This is intentionally not a durable queue and does
 * not provide processing acknowledgements; high-volume work requiring independent consumer
 * backpressure belongs in a dedicated queue/domain stream.
 */
public class InMemoryEventBus(
  private val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
) : EventPublisher, EventSubscriber, AutoCloseable {
  private val closed = AtomicBoolean(false)
  private val schemas = ConcurrentHashMap<String, Class<out Event>>()
  private val streams = ConcurrentHashMap<TopicScopeKey, TopicStream<*>>()

  override suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    if (closed.get()) return DeliveryResult.Rejected(RejectionReason.CLOSED)
    val stream = streamFor(topic, metadata.scopeId)
    val subscribers = stream.flow.subscriptionCount.value
    if (subscribers == 0) return DeliveryResult.NoSubscribers
    stream.flow.emit(EventEnvelope(topic.id, metadata, event))
    return if (closed.get()) DeliveryResult.Rejected(RejectionReason.CLOSED)
    else DeliveryResult.Accepted(subscribers)
  }

  override fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    if (closed.get()) return DeliveryResult.Rejected(RejectionReason.CLOSED)
    val stream = streamFor(topic, metadata.scopeId)
    val subscribers = stream.flow.subscriptionCount.value
    if (subscribers == 0) return DeliveryResult.NoSubscribers
    val accepted = stream.flow.tryEmit(EventEnvelope(topic.id, metadata, event))
    return if (accepted) DeliveryResult.Accepted(subscribers)
    else DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)
  }

  override fun <T : Event> events(topic: EventTopic<T>, scopeId: ScopeId): Flow<EventEnvelope<T>> {
    check(!closed.get()) { "Event bus is closed" }
    val stream = streamFor(topic, scopeId)
    return stream.flow.map { envelope ->
      topic.eventClass.cast(envelope.payload)
      @Suppress("UNCHECKED_CAST")
      (envelope as EventEnvelope<T>)
    }
  }

  /** Collector count for diagnostics; it is not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(topic: EventTopic<T>, scopeId: ScopeId): Int =
    streamFor(topic, scopeId).flow.subscriptionCount.value

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      streams.clear()
      schemas.clear()
    }
  }

  private fun <T : Event> streamFor(topic: EventTopic<T>, scopeId: ScopeId): TopicStream<T> {
    check(!closed.get()) { "Event bus is closed" }
    val registeredClass = schemas.putIfAbsent(topic.id, topic.eventClass)
    require(registeredClass == null || registeredClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${registeredClass?.name}, " +
        "not ${topic.eventClass.name}"
    }
    val key = TopicScopeKey(topic.id, scopeId)
    val existing = streams[key]
    if (existing != null) {
      require(existing.eventClass == topic.eventClass) {
        "Topic id '${topic.id}' is already registered for ${existing.eventClass.name}, " +
          "not ${topic.eventClass.name}"
      }
      @Suppress("UNCHECKED_CAST")
      return existing as TopicStream<T>
    }
    val created = TopicStream(
      topic.eventClass,
      MutableSharedFlow(
        replay = 0,
        extraBufferCapacity = bufferPolicy.capacity,
        onBufferOverflow = bufferPolicy.overflow,
      ),
    )
    val winner = streams.putIfAbsent(key, created) ?: created
    require(winner.eventClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${winner.eventClass.name}, " +
        "not ${topic.eventClass.name}"
    }
    @Suppress("UNCHECKED_CAST")
    return winner as TopicStream<T>
  }

  private data class TopicScopeKey(val topicId: String, val scopeId: ScopeId)

  private class TopicStream<T : Event>(
    val eventClass: Class<T>,
    val flow: MutableSharedFlow<EventEnvelope<T>>,
  )
}
