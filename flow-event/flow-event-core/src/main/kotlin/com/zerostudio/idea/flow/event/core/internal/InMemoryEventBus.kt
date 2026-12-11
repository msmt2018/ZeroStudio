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
import com.zerostudio.idea.flow.event.core.model.EventSequence
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-process typed broadcast implementation partitioned by topic and scope.
 *
 * Collectors in one scope share a buffer. This is intentionally not a durable queue and does
 * not provide processing acknowledgements; high-volume work requiring independent consumer
 * backpressure belongs in a dedicated queue/domain stream.
 *
 * [close] is the admission boundary: operations that acquire a stream before close are already
 * admitted and may finish; operations starting after close are rejected. Closing also completes
 * all active and subsequently collected event flows.
 */
public class InMemoryEventBus(
  private val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
) : EventPublisher, EventSubscriber, AutoCloseable {
  private val lock = Any()
  private var closed: Boolean = false
  private val closedState = MutableStateFlow(false)
  private val schemas = HashMap<String, Class<out Event>>()
  private val streams = HashMap<TopicScopeKey, TopicStream<*>>()

  init {
    require(bufferPolicy.overflow == BufferOverflow.SUSPEND) {
      "InMemoryEventBus only supports SUSPEND overflow; lossy policies require a stream " +
        "implementation that can report dropped events explicitly"
    }
  }

  override suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    val stream = streamFor(topic, metadata.scopeId, createIfMissing = false)
      ?: return if (isClosed) DeliveryResult.Rejected(RejectionReason.CLOSED) else DeliveryResult.NoSubscribers
    return stream.publishMutex.withLock {
      val subscribers = stream.flow.subscriptionCount.value
      if (subscribers == 0) return@withLock DeliveryResult.NoSubscribers

      val envelope = EventEnvelope(
        topic.id,
        metadata.copy(sequence = stream.currentSequence()),
        event,
      )
      stream.flow.emit(envelope)
      stream.advanceSequence()
      DeliveryResult.Accepted(subscribers)
    }
  }

  override fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    val stream = streamFor(topic, metadata.scopeId, createIfMissing = false)
      ?: return if (isClosed) DeliveryResult.Rejected(RejectionReason.CLOSED) else DeliveryResult.NoSubscribers
    if (!stream.publishMutex.tryLock()) {
      return DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS)
    }
    try {
      val subscribers = stream.flow.subscriptionCount.value
      if (subscribers == 0) return DeliveryResult.NoSubscribers

      val envelope = EventEnvelope(
        topic.id,
        metadata.copy(sequence = stream.currentSequence()),
        event,
      )
      val accepted = stream.flow.tryEmit(envelope)
      if (!accepted) return DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)

      stream.advanceSequence()
      return DeliveryResult.Accepted(subscribers)
    } finally {
      stream.publishMutex.unlock()
    }
  }

  override fun <T : Event> events(topic: EventTopic<T>, scopeId: ScopeId): Flow<EventEnvelope<T>> {
    val stream = streamFor(topic, scopeId)
      ?: throw IllegalStateException("Event bus is closed")

    return channelFlow {
      val eventJob = launch {
        stream.flow.collect { envelope ->
          topic.eventClass.cast(envelope.payload)
          send(envelope)
        }
      }
      val closeJob = launch {
        closedState.first { it }
        eventJob.cancel()
      }

      try {
        eventJob.join()
      } finally {
        closeJob.cancel()
        eventJob.cancel()
      }
    }.buffer(Channel.RENDEZVOUS)
  }

  /** Number of allocated topic/scope partitions; intended for diagnostics and leak tests. */
  public val activePartitionCount: Int
    get() = synchronized(lock) { streams.size }

  /** Collector count for diagnostics; it is not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(topic: EventTopic<T>, scopeId: ScopeId): Int =
    streamFor(topic, scopeId, createIfMissing = false)?.flow?.subscriptionCount?.value ?: 0

  private val isClosed: Boolean
    get() = synchronized(lock) { closed }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      streams.clear()
      schemas.clear()
      closedState.value = true
    }
  }

  /**
   * Returns null after close. Registry mutation and close share one monitor, so a stream cannot
   * be created after the close boundary or escape a partially-cleared registry.
   */
  private fun <T : Event> streamFor(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    createIfMissing: Boolean = true,
  ): TopicStream<T>? = synchronized(lock) {
    if (closed) return@synchronized null

    val registeredClass = schemas[topic.id]
    require(registeredClass == null || registeredClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${registeredClass?.name}, " +
        "not ${topic.eventClass.name}"
    }
    if (registeredClass == null) schemas[topic.id] = topic.eventClass

    val key = TopicScopeKey(topic.id, scopeId)
    val existing = streams[key]
    if (existing != null) {
      require(existing.eventClass == topic.eventClass) {
        "Topic id '${topic.id}' is already registered for ${existing.eventClass.name}, " +
          "not ${topic.eventClass.name}"
      }
      @Suppress("UNCHECKED_CAST")
      return@synchronized existing as TopicStream<T>
    }

    if (!createIfMissing) return@synchronized null

    val created = TopicStream(
      topic.eventClass,
      MutableSharedFlow(
        replay = 0,
        extraBufferCapacity = bufferPolicy.capacity,
        onBufferOverflow = bufferPolicy.overflow,
      ),
    )
    streams[key] = created
    created
  }

  private data class TopicScopeKey(val topicId: String, val scopeId: ScopeId)

  private class TopicStream<T : Event>(
    val eventClass: Class<T>,
    val flow: MutableSharedFlow<EventEnvelope<T>>,
  ) {
    val publishMutex = Mutex()
    private var nextSequence: Long = 0

    fun currentSequence(): EventSequence {
      check(nextSequence < Long.MAX_VALUE) { "Event sequence exhausted for topic stream" }
      return EventSequence(nextSequence)
    }

    fun advanceSequence() {
      nextSequence++
    }
  }
}
