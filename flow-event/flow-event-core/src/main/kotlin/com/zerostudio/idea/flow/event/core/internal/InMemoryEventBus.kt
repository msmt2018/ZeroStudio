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
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * In-process typed broadcast implementation partitioned by topic and exact scope.
 *
 * A partition is created on first collection and removed after its last collector is released.
 * Publishing to a partition with no active collectors does not allocate or retain a stream.
 *
 * All collectors in one partition share one bounded SharedFlow buffer. Backpressure is therefore
 * shared by that partition; this is not an independent-consumer queue or a durable message log.
 * [close] ends active upstream collections without cancelling the caller-owned collector jobs.
 */
public class InMemoryEventBus(
  private val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
) : EventPublisher, EventSubscriber, AutoCloseable {
  private val lock = Any()
  private var closed: Boolean = false
  // Schema identities must not pin plugin class loaders after their last active partition exits.
  private val schemaReferenceQueue = ReferenceQueue<Class<out Event>>()
  private val schemas = HashMap<String, SchemaReference>()
  private val streams = HashMap<TopicScopeKey, TopicStream<*>>()

  override suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    val lookup = lookupForPublish(topic, metadata.scopeId)
    if (lookup.closed) return DeliveryResult.Rejected(RejectionReason.CLOSED)
    val stream = lookup.stream ?: return DeliveryResult.NoSubscribers

    return stream.publishMutex.withLock {
      val subscriberCount = activeSubscriberCount(stream)
      if (subscriberCount == 0) {
        return@withLock if (isClosed()) {
          DeliveryResult.Rejected(RejectionReason.CLOSED)
        } else {
          DeliveryResult.NoSubscribers
        }
      }

      val envelope = EventEnvelope(
        topicId = topic.id,
        metadata = metadata.copy(sequence = stream.nextSequence()),
        payload = event,
      )
      stream.events.emit(envelope)
      stream.advanceSequence()
      DeliveryResult.Accepted(subscriberCount)
    }
  }

  override fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    val lookup = lookupForPublish(topic, metadata.scopeId)
    if (lookup.closed) return DeliveryResult.Rejected(RejectionReason.CLOSED)
    val stream = lookup.stream ?: return DeliveryResult.NoSubscribers

    if (!stream.publishMutex.tryLock()) {
      return DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS)
    }

    try {
      val subscriberCount = activeSubscriberCount(stream)
      if (subscriberCount == 0) {
        return if (isClosed()) {
          DeliveryResult.Rejected(RejectionReason.CLOSED)
        } else {
          DeliveryResult.NoSubscribers
        }
      }

      val envelope = EventEnvelope(
        topicId = topic.id,
        metadata = metadata.copy(sequence = stream.nextSequence()),
        payload = event,
      )
      if (!stream.events.tryEmit(envelope)) {
        return DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)
      }

      stream.advanceSequence()
      return DeliveryResult.Accepted(subscriberCount)
    } finally {
      stream.publishMutex.unlock()
    }
  }

  override fun <T : Event> events(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): Flow<EventEnvelope<T>> = channelFlow {
    val key = TopicScopeKey(topic.id, scopeId)
    val stream = acquireStream(topic, scopeId)
      ?: throw IllegalStateException("Event bus is closed")

    val eventJob = launch {
      stream.events.collect { envelope ->
        topic.eventClass.cast(envelope.payload)
        send(envelope)
      }
    }
    val closeJob = launch {
      stream.closedSignal.await()
      eventJob.cancel()
    }

    try {
      eventJob.join()
    } finally {
      closeJob.cancel()
      eventJob.cancel()
      releaseStream(key, stream)
    }
  }.buffer(Channel.RENDEZVOUS)

  /** Active collectors in the exact topic/scope partition; not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(topic: EventTopic<T>, scopeId: ScopeId): Int {
    val stream = synchronized(lock) {
      @Suppress("UNCHECKED_CAST")
      streams[TopicScopeKey(topic.id, scopeId)] as? TopicStream<T>
    } ?: return 0
    return stream.events.subscriptionCount.value
  }

  /** Number of live partitions. Exposed for diagnostics and lifecycle contract verification. */
  public fun activePartitionCount(): Int = synchronized(lock) { streams.size }

  override fun close() {
    val toClose = synchronized(lock) {
      if (closed) return
      closed = true
      val active = streams.values.toList()
      streams.clear()
      schemas.clear()
      active
    }
    toClose.forEach { it.closedSignal.complete(Unit) }
  }

  private fun <T : Event> acquireStream(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): TopicStream<T>? = synchronized(lock) {
    if (closed) return@synchronized null
    validateSchema(topic)

    val key = TopicScopeKey(topic.id, scopeId)
    val existing = streams[key]
    if (existing != null) {
      require(existing.eventClass == topic.eventClass) {
        "Topic id '${topic.id}' is already registered for ${existing.eventClass.name}, " +
          "not ${topic.eventClass.name}"
      }
      @Suppress("UNCHECKED_CAST")
      val typed = existing as TopicStream<T>
      typed.activeCollectors++
      return@synchronized typed
    }

    TopicStream(topic.eventClass, bufferPolicy).also {
      it.activeCollectors = 1
      streams[key] = it
    }
  }

  private fun <T : Event> lookupForPublish(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): PublishLookup<T> = synchronized(lock) {
    if (closed) return@synchronized PublishLookup(closed = true, stream = null)

    val stream = streams[TopicScopeKey(topic.id, scopeId)]
    if (stream == null || stream.activeCollectors == 0) {
      return@synchronized PublishLookup(closed = false, stream = null)
    }

    require(stream.eventClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${stream.eventClass.name}, " +
        "not ${topic.eventClass.name}"
    }
    @Suppress("UNCHECKED_CAST")
    PublishLookup(closed = false, stream = stream as TopicStream<T>)
  }

  private fun <T : Event> validateSchema(topic: EventTopic<T>) {
    drainCollectedSchemas()
    val registeredClass = schemas[topic.id]?.get()
    require(registeredClass == null || registeredClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${registeredClass?.name}, " +
        "not ${topic.eventClass.name}"
    }
    if (registeredClass == null) {
      schemas[topic.id] = SchemaReference(topic.id, topic.eventClass, schemaReferenceQueue)
    }
  }

  private fun releaseStream(key: TopicScopeKey, stream: TopicStream<*>) {
    // Collector cancellation must not wait for a different slow collector's publisher lock.
    synchronized(lock) {
      if (stream.activeCollectors > 0) stream.activeCollectors--
      if (!closed && stream.activeCollectors == 0 && streams[key] === stream) {
        streams.remove(key)
        if (streams.keys.none { it.topicId == key.topicId }) {
          schemas.remove(key.topicId)
        }
      }
    }
  }

  private fun activeSubscriberCount(stream: TopicStream<*>): Int =
    synchronized(lock) {
      if (closed) 0 else stream.events.subscriptionCount.value
    }

  private fun isClosed(): Boolean = synchronized(lock) { closed }

  private fun drainCollectedSchemas() {
    while (true) {
      val reference = schemaReferenceQueue.poll() as? SchemaReference ?: return
      if (schemas[reference.topicId] === reference) {
        schemas.remove(reference.topicId)
      }
    }
  }

  private class SchemaReference(
    val topicId: String,
    eventClass: Class<out Event>,
    queue: ReferenceQueue<Class<out Event>>,
  ) : WeakReference<Class<out Event>>(eventClass, queue)

  private data class PublishLookup<T : Event>(
    val closed: Boolean,
    val stream: TopicStream<T>?,
  )

  private data class TopicScopeKey(val topicId: String, val scopeId: ScopeId)

  private class TopicStream<T : Event>(
    val eventClass: Class<T>,
    policy: BufferPolicy,
  ) {
    val events = MutableSharedFlow<EventEnvelope<T>>(
      replay = 0,
      extraBufferCapacity = policy.capacity,
    )
    val publishMutex = Mutex()
    val closedSignal = CompletableDeferred<Unit>()
    var activeCollectors: Int = 0
    private var nextSequence: Long = 0

    fun nextSequence(): EventSequence {
      check(nextSequence < Long.MAX_VALUE) { "Event sequence exhausted for partition" }
      return EventSequence(nextSequence)
    }

    fun advanceSequence() {
      nextSequence++
    }
  }
}
