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
import com.zerostudio.idea.flow.event.core.util.EventValidation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.selects.onAwait
import kotlinx.coroutines.selects.onJoin

/**
 * In-process typed broadcast implementation partitioned by topic and scope.
 *
 * Collectors in one scope share a buffer. This is intentionally not a durable queue and does
 * not provide processing acknowledgements; high-volume work requiring independent consumer
 * backpressure belongs in a dedicated queue/domain stream.
 *
 * Partitions are allocated lazily on collection and evicted when their final stream operation
 * releases its lease. Sequence counters survive idle partition eviction until [releaseScope] or
 * [close], so a scope can stop and resume without resetting its in-process sequence.
 *
 * [close] is the admission boundary: operations that acquired a stream before close may finish;
 * operations starting after close are rejected. Closing also completes active event flows.
 */
public class InMemoryEventBus(
  private val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
) : EventPublisher, EventSubscriber, AutoCloseable {
  private val lock = Any()
  private var closed: Boolean = false
  private val closeSignal = CompletableDeferred<Unit>()
  private val activeUpstreams = HashSet<Job>()
  private val schemas = HashMap<String, TopicSchema>()
  private val streams = HashMap<TopicScopeKey, TopicStream<*>>()
  private val nextSequences = HashMap<TopicScopeKey, Long>()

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
    EventValidation.validatePayload(topic, event)
    EventValidation.validateMetadata(topic, metadata)
    val key = TopicScopeKey(topic.id, metadata.scopeId)
    val stream = acquireStream(topic, metadata.scopeId, createIfMissing = false)
      ?: return if (isClosed) DeliveryResult.Rejected(RejectionReason.CLOSED) else DeliveryResult.NoSubscribers

    return try {
      stream.publishMutex.withLock {
        val subscribers = stream.flow.subscriptionCount.value
        if (subscribers == 0) return@withLock DeliveryResult.NoSubscribers

        val envelope = stream.envelope(topic.id, metadata, event)
        if (!emitUntilClosed(stream, envelope)) {
          return@withLock DeliveryResult.Rejected(RejectionReason.CLOSED)
        }
        stream.accepted(subscribers)
      }
    } finally {
      releaseStream(key, stream)
    }
  }

  override fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult {
    EventValidation.validatePayload(topic, event)
    EventValidation.validateMetadata(topic, metadata)
    val key = TopicScopeKey(topic.id, metadata.scopeId)
    val stream = acquireStream(topic, metadata.scopeId, createIfMissing = false)
      ?: return if (isClosed) DeliveryResult.Rejected(RejectionReason.CLOSED) else DeliveryResult.NoSubscribers

    return try {
      if (!stream.publishMutex.tryLock()) {
        return DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS)
      }
      try {
        val subscribers = stream.flow.subscriptionCount.value
        if (subscribers == 0) return DeliveryResult.NoSubscribers

        val envelope = stream.envelope(topic.id, metadata, event)
        if (!stream.flow.tryEmit(envelope)) {
          return DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)
        }

        stream.accepted(subscribers)
      } finally {
        stream.publishMutex.unlock()
      }
    } finally {
      releaseStream(key, stream)
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  override fun <T : Event> events(topic: EventTopic<T>, scopeId: ScopeId): Flow<EventEnvelope<T>> {
    check(!isClosed) { "Event bus is closed" }
    val key = TopicScopeKey(topic.id, scopeId)

    return channelFlow {
      val stream = acquireStream(topic, scopeId, createIfMissing = true)
        ?: return@channelFlow
      try {
        collectPartition(stream, topic)
      } finally {
        releaseStream(key, stream)
      }
    }.buffer(Channel.RENDEZVOUS)
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private suspend fun <T : Event> ProducerScope<EventEnvelope<T>>.collectPartition(
    stream: TopicStream<T>,
    topic: EventTopic<T>,
  ) {
    val upstream = launch(start = CoroutineStart.LAZY) {
      stream.flow.collect { envelope ->
        EventValidation.validateEnvelope(topic, envelope)
        send(envelope)
      }
    }
    if (!registerUpstream(upstream)) {
      upstream.cancel()
      return
    }

    try {
      upstream.start()
      upstream.join()
    } finally {
      unregisterUpstream(upstream)
      upstream.cancelAndJoin()
    }
  }

  /**
   * Runs the potentially suspending SharedFlow emission as an owned child operation so bus close
   * can release a blocked publisher without cancelling the caller's CoroutineScope.
   *
   * A completed emission wins a close race; otherwise close cancels only the emission child and
   * the publish call returns an explicit CLOSED rejection.
   */
  private suspend fun <T : Event> emitUntilClosed(
    stream: TopicStream<T>,
    envelope: EventEnvelope<T>,
  ): Boolean {
    if (closeSignal.isCompleted) return false

    // Most publishes fit the configured buffer and need no child coroutine or scope allocation.
    if (stream.flow.tryEmit(envelope)) return true

    return coroutineScope {
      if (closeSignal.isCompleted) return@coroutineScope false

      val emission = launch(start = CoroutineStart.UNDISPATCHED) {
        stream.flow.emit(envelope)
      }

      select {
        emission.onJoin {
          emission.join()
          true
        }
        closeSignal.onAwait {
          if (!emission.isCompleted) emission.cancel()
          emission.join()
          !emission.isCancelled
        }
      }
    }
  }

  private fun registerUpstream(job: Job): Boolean = synchronized(lock) {
    if (closed) false else activeUpstreams.add(job)
  }

  private fun unregisterUpstream(job: Job) {
    synchronized(lock) { activeUpstreams.remove(job) }
  }

  /** Number of currently allocated topic/scope partitions; intended for diagnostics and leak tests. */
  public val activePartitionCount: Int
    get() = synchronized(lock) { streams.size }

  /** Number of retained per-scope sequence counters awaiting explicit scope release. */
  public val retainedSequenceCount: Int
    get() = synchronized(lock) { nextSequences.size }

  /** Number of upstream collectors currently owned by this bus. */
  public val activeUpstreamCount: Int
    get() = synchronized(lock) { activeUpstreams.size }

  /** Collector count for diagnostics; it is not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(topic: EventTopic<T>, scopeId: ScopeId): Int =
    synchronized(lock) {
      streams[TopicScopeKey(topic.id, scopeId)]?.flow?.subscriptionCount?.value ?: 0
    }

  /**
   * Releases sequence history for a scope after its owners have stopped all subscriptions and
   * publishers. Returns false while any stream operation still holds a partition lease.
   *
   * Scope IDs must not be reused after successful release; a newly created scope starts at sequence
   * zero. This explicit boundary prevents long-lived IDE sessions from retaining closed document
   * and project sequence metadata forever.
   */
  public fun releaseScope(scopeId: ScopeId): Boolean = synchronized(lock) {
    if (streams.keys.any { it.scopeId == scopeId }) return@synchronized false
    nextSequences.keys.removeAll { it.scopeId == scopeId }
    true
  }

  private val isClosed: Boolean
    get() = synchronized(lock) { closed }

  override fun close() {
    val upstreams = synchronized(lock) {
      if (closed) return
      closed = true
      closeSignal.complete(Unit)
      streams.clear()
      schemas.clear()
      nextSequences.clear()
      activeUpstreams.toList().also { activeUpstreams.clear() }
    }
    upstreams.forEach { it.cancel() }
  }

  /**
   * Acquires a stream lease under the same lock as registry mutation and close. Publisher calls
   * never allocate an inactive partition; collection is the only partition creation path.
   */
  private fun <T : Event> acquireStream(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    createIfMissing: Boolean,
  ): TopicStream<T>? = synchronized(lock) {
    if (closed) return@synchronized null
    validateTopicSchema(topic)

    val key = TopicScopeKey(topic.id, scopeId)
    acquireExistingStream(key, topic) ?: createStream(key, topic, createIfMissing)
  }

  private fun <T : Event> validateTopicSchema(topic: EventTopic<T>) {
    val registeredSchema = schemas[topic.id]
    require(
      registeredSchema == null ||
        (registeredSchema.eventClass == topic.eventClass &&
          registeredSchema.schemaVersion == topic.schemaVersion),
    ) {
      "Topic id '${topic.id}' is already registered for " +
        "${registeredSchema?.eventClass?.name} schema ${registeredSchema?.schemaVersion}, " +
        "not ${topic.eventClass.name} schema ${topic.schemaVersion}"
    }
    if (registeredSchema == null) {
      schemas[topic.id] = TopicSchema(topic.eventClass, topic.schemaVersion)
    }
  }

  private fun <T : Event> acquireExistingStream(
    key: TopicScopeKey,
    topic: EventTopic<T>,
  ): TopicStream<T>? {
    val existing = streams[key] ?: return null
    require(existing.eventClass == topic.eventClass) {
      "Topic id '${topic.id}' is already registered for ${existing.eventClass.name}, " +
        "not ${topic.eventClass.name}"
    }
    existing.acquire()
    @Suppress("UNCHECKED_CAST")
    return existing as TopicStream<T>
  }

  private fun <T : Event> createStream(
    key: TopicScopeKey,
    topic: EventTopic<T>,
    createIfMissing: Boolean,
  ): TopicStream<T>? {
    if (!createIfMissing) return null

    val created = TopicStream(
      topic.eventClass,
      MutableSharedFlow(
        replay = 0,
        extraBufferCapacity = bufferPolicy.capacity,
        onBufferOverflow = bufferPolicy.overflow,
      ),
      nextSequences[key] ?: 0L,
    )
    created.acquire()
    streams[key] = created
    return created
  }

  /** Releases a lease and atomically evicts an idle partition while preserving its sequence. */
  private fun releaseStream(key: TopicScopeKey, stream: TopicStream<*>) {
    synchronized(lock) {
      if (closed) return
      val remaining = stream.release()
      if (remaining == 0 && stream.flow.subscriptionCount.value == 0 && streams[key] === stream) {
        nextSequences[key] = stream.nextSequence
        streams.remove(key)
      }
    }
  }

  private data class TopicScopeKey(val topicId: String, val scopeId: ScopeId)

  private data class TopicSchema(
    val eventClass: Class<out Event>,
    val schemaVersion: Int,
  )

  private class TopicStream<T : Event>(
    val eventClass: Class<T>,
    val flow: MutableSharedFlow<EventEnvelope<T>>,
    initialSequence: Long,
  ) {
    val publishMutex = Mutex()
    private var leases: Int = 0
    var nextSequence: Long = initialSequence
      private set

    fun acquire() {
      check(leases < Int.MAX_VALUE) { "Event stream lease count exhausted" }
      leases++
    }

    fun release(): Int {
      check(leases > 0) { "Event stream lease underflow" }
      return --leases
    }

    fun currentSequence(): EventSequence {
      check(nextSequence < Long.MAX_VALUE) { "Event sequence exhausted for topic stream" }
      return EventSequence(nextSequence)
    }

    fun envelope(
      topicId: String,
      metadata: EventMetadata,
      event: T,
    ): EventEnvelope<T> = EventEnvelope(
      topicId,
      metadata.copy(sequence = currentSequence()),
      event,
    )

    fun accepted(subscriberCount: Int): DeliveryResult.Accepted {
      advanceSequence()
      return DeliveryResult.Accepted(subscriberCount)
    }

    fun advanceSequence() {
      nextSequence++
    }
  }
}
