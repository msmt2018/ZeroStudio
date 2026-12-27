package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.CoreEventBusDiagnostics
import com.zerostudio.idea.flow.event.core.api.CoreEventBusSnapshot
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.EventPublisherCapabilities
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.guard.ReentrantPublishGuard
import com.zerostudio.idea.flow.event.core.delivery.BackpressurePolicy
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryMode
import com.zerostudio.idea.flow.event.core.delivery.EventDeliveryOptions
import com.zerostudio.idea.flow.event.core.delivery.OverflowPolicy
import com.zerostudio.idea.flow.event.core.delivery.ReliabilityLevel
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.EventSequence
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistration
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistry
import com.zerostudio.idea.flow.event.core.util.EventValidation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.onSend
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.selects.select
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * In-process typed broadcast bus with independently buffered hierarchical scope partitions.
 *
 * A partition is keyed by topic, subscription scope and matching mode. The read-optimized
 * [SubscriptionRegistry] routes each event only to matching partitions, nearest scope first.
 * Collectors in one partition share a bounded SharedFlow; unrelated scope partitions have
 * independent backpressure and lifecycle. Publisher admission is serialized per partition, so
 * sequence order follows the partition mutex acquisition order, not wall-clock call initiation.
 *
 * Publishing with no active matching collectors does not allocate or retain a stream. Closing
 * the bus ends active upstream collections without cancelling caller-owned collector jobs.
 */
public class InMemoryEventBus(
  private val bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
  private val reentrantPublishGuard: ReentrantPublishGuard = ReentrantPublishGuard(),
) : ScopedEventBus, CoreEventBusDiagnostics, AutoCloseable {
  /**
   * Creates a bus using the supported subset of the shared-broadcast delivery contract.
   *
   * This bus has no replay store and does not implement lossy overflow, durability,
   * acknowledgements, or non-suspending producer flow control. Concurrent publishers are
   * serialized per partition; ORDERED describes that admission order only.
   */
  public constructor(options: EventDeliveryOptions) : this(options.toInMemoryBufferPolicy())

  private val lock = Any()
  /**
   * Owns suspended SharedFlow emitters independently from publisher Jobs. Closing the bus
   * cancels this parent without cancelling caller-owned publisher or collector Jobs.
   */
  private val emissionOwner = SupervisorJob()
  private var closed: Boolean = false
  private val schemas = HashMap<String, TopicSchema>()
  private val topicPartitionCounts = HashMap<String, Int>()
  private val streams = HashMap<TopicScopeKey, TopicStream<*>>()
  /**
   * Sequence counters intentionally outlive idle stream partitions. A scope owner must call
   * [releaseScope] when its lifetime ends so these small counters can be reclaimed explicitly.
   */
  private val sequenceCounters = HashMap<TopicScopeKey, Long>()
  /** Reverse index keeps explicit scope reclamation proportional to that scope's retained keys. */
  private val sequenceKeysByScope = HashMap<ScopeId, MutableSet<TopicScopeKey>>()
  private val activeUpstreamByScope = HashMap<ScopeId, Int>()
  private val activePublishersByScope = HashMap<ScopeId, Int>()
  /** Live partition count by owner scope; avoids scanning every topic during scope teardown. */
  private val activePartitionsByScope = HashMap<ScopeId, Int>()
  private var activeUpstreamCollectors: Int = 0
  private val subscriptions = SubscriptionRegistry<TopicStream<*>>()
  private val backpressureRejections = AtomicLong(0L)

  /** Backend capability declaration for the configured bounded in-memory partition buffer. */
  public val capabilities: EventPublisherCapabilities
    get() = EventPublisherCapabilities(
      replay = false,
      lossyOverflow = false,
      orderedPerPartition = true,
      durable = false,
      maxBufferCapacity = bufferPolicy.capacity,
    )

  override suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult = reentrantPublishGuard.guarded {
    mapLegacyResult(
      publishInternal(
        topic,
        event,
        null,
        metadata,
        includeDescendants = false,
      ),
    )
  }

  override fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): DeliveryResult = mapLegacyResult(
    tryPublishInternal(
      topic,
      event,
      null,
      metadata,
      includeDescendants = false,
    ),
  )

  override suspend fun <T : Event> publishScoped(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope,
    metadata: EventMetadata,
  ): ScopedDeliveryResult = reentrantPublishGuard.guarded {
    publishInternal(
      topic,
      event,
      eventScope,
      metadata,
      includeDescendants = true,
    )
  }

  private suspend fun <T : Event> publishInternal(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope?,
    metadata: EventMetadata,
    includeDescendants: Boolean,
  ): ScopedDeliveryResult {
    if (eventScope != null) validateEventScope(eventScope, metadata)
    if (isClosedForTopic(topic)) return ScopedDeliveryResult.Rejected(RejectionReason.CLOSED)
    EventValidation.validate(topic, event, metadata)

    var matchedPartitions = 0
    var acceptedSubscribers = 0
    var rejectedPartitions = 0
    val publishToCandidate: suspend (TopicStream<*>) -> Unit = { candidate ->
      if (includeDescendants || candidate.mode == EventScopeMatcher.Mode.EXACT) {
        @Suppress("UNCHECKED_CAST")
        val stream = candidate as TopicStream<T>
        if (beginPublish(topic.id, stream)) {
          try {
            matchedPartitions++
            val accepted = stream.publishMutex.withLock {
              val count = activeSubscriberCount(stream)
              if (count == 0) {
                false
              } else {
                val envelope = EventEnvelope(
                  topicId = topic.id,
                  metadata = metadata.copy(sequence = stream.nextSequence()),
                  payload = event,
                )
                val emitted = emitUnlessClosed(stream, envelope)
                if (emitted) {
                  stream.advanceSequence()
                  synchronized(lock) {
                    if (!closed) {
                      retainSequenceCounterLocked(
                        TopicScopeKey(topic.id, stream.scopeId, stream.mode),
                        stream.currentSequence(),
                      )
                    }
                  }
                  acceptedSubscribers += count
                }
                emitted
              }
            }
            if (!accepted && isClosed()) rejectedPartitions++
          } finally {
            endPublish(topic.id, stream)
          }
        }
      }
    }
    if (eventScope == null) {
      subscriptions.forEachExactMatchingSuspending(topic.id, metadata.scopeId, publishToCandidate)
    } else {
      subscriptions.forEachMatchingSuspending(topic.id, eventScope, publishToCandidate)
    }

    if (matchedPartitions == 0) {
      return if (isClosed()) ScopedDeliveryResult.Rejected(RejectionReason.CLOSED)
      else ScopedDeliveryResult.NoSubscribers
    }

    return when {
      acceptedSubscribers == 0 && rejectedPartitions > 0 ->
        ScopedDeliveryResult.Rejected(RejectionReason.CLOSED)
      acceptedSubscribers == 0 -> ScopedDeliveryResult.NoSubscribers
      rejectedPartitions > 0 -> ScopedDeliveryResult.PartiallyAccepted(
        acceptedSubscriberCount = acceptedSubscribers,
        rejectedPartitionCount = rejectedPartitions,
        rejectionReason = RejectionReason.CLOSED,
      )
      else -> ScopedDeliveryResult.Accepted(acceptedSubscribers)
    }
  }

  override fun <T : Event> tryPublishScoped(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope,
    metadata: EventMetadata,
  ): ScopedDeliveryResult = tryPublishInternal(
    topic,
    event,
    eventScope,
    metadata,
    includeDescendants = true,
  )

  private fun <T : Event> tryPublishInternal(
    topic: EventTopic<T>,
    event: T,
    eventScope: EventScope?,
    metadata: EventMetadata,
    includeDescendants: Boolean,
  ): ScopedDeliveryResult {
    if (eventScope != null) validateEventScope(eventScope, metadata)
    if (isClosedForTopic(topic)) return ScopedDeliveryResult.Rejected(RejectionReason.CLOSED)
    EventValidation.validate(topic, event, metadata)

    var matchedPartitions = 0
    var acceptedSubscribers = 0
    var rejectedPartitions = 0
    var firstRejection: RejectionReason? = null

    val tryPublishToCandidate: (TopicStream<*>) -> Unit = { candidate ->
      if (includeDescendants || candidate.mode == EventScopeMatcher.Mode.EXACT) {
        @Suppress("UNCHECKED_CAST")
        val stream = candidate as TopicStream<T>
        if (beginPublish(topic.id, stream)) {
          try {
            matchedPartitions++
            if (!stream.publishMutex.tryLock()) {
              rejectedPartitions++
              incrementSaturated(backpressureRejections)
              if (firstRejection == null) firstRejection = RejectionReason.PUBLISH_IN_PROGRESS
            } else {
              try {
                synchronized(lock) {
                  if (closed) {
                    rejectedPartitions++
                    if (firstRejection == null) firstRejection = RejectionReason.CLOSED
                  } else {
                    val count = stream.events.subscriptionCount.value
                    if (count > 0) {
                      val envelope = EventEnvelope(
                        topicId = topic.id,
                        metadata = metadata.copy(sequence = stream.nextSequence()),
                        payload = event,
                      )
                      if (stream.events.tryEmit(envelope)) {
                        stream.advanceSequence()
                        retainSequenceCounterLocked(
                          TopicScopeKey(topic.id, stream.scopeId, stream.mode),
                          stream.currentSequence(),
                        )
                        acceptedSubscribers += count
                      } else {
                        rejectedPartitions++
                        incrementSaturated(backpressureRejections)
                        if (firstRejection == null) firstRejection = RejectionReason.BUFFER_FULL
                      }
                    }
                  }
                }
              } finally {
                stream.publishMutex.unlock()
              }
            }
          } finally {
            endPublish(topic.id, stream)
          }
        }
      }
    }
    if (eventScope == null) {
      subscriptions.forEachExactMatching(topic.id, metadata.scopeId, tryPublishToCandidate)
    } else {
      subscriptions.forEachMatching(topic.id, eventScope, tryPublishToCandidate)
    }

    if (matchedPartitions == 0 || (acceptedSubscribers == 0 && rejectedPartitions == 0)) {
      return if (isClosed()) ScopedDeliveryResult.Rejected(RejectionReason.CLOSED)
      else ScopedDeliveryResult.NoSubscribers
    }
    if (acceptedSubscribers > 0 && rejectedPartitions > 0) {
      return ScopedDeliveryResult.PartiallyAccepted(
        acceptedSubscriberCount = acceptedSubscribers,
        rejectedPartitionCount = rejectedPartitions,
        rejectionReason = checkNotNull(firstRejection),
      )
    }
    if (acceptedSubscribers > 0) return ScopedDeliveryResult.Accepted(acceptedSubscribers)
    return ScopedDeliveryResult.Rejected(checkNotNull(firstRejection))
  }

  override fun <T : Event> events(
    topic: EventTopic<T>,
    scopeId: ScopeId,
  ): Flow<EventEnvelope<T>> = eventsInternal(topic, scopeId, null, EventScopeMatcher.Mode.EXACT)

  override fun <T : Event> eventsScoped(
    topic: EventTopic<T>,
    subscriptionScope: EventScope,
    mode: EventScopeMatcher.Mode,
  ): Flow<EventEnvelope<T>> =
    eventsInternal(topic, subscriptionScope.id, subscriptionScope, mode)

  private fun <T : Event> eventsInternal(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    subscriptionScope: EventScope?,
    mode: EventScopeMatcher.Mode,
  ): Flow<EventEnvelope<T>> {
    // Preserve the eager API contract for subscriptions created after shutdown. A Flow obtained
    // before shutdown remains collectable and completes empty if collection starts afterwards.
    synchronized(lock) {
      check(!closed) { "Event bus is closed" }
    }

    return flow {
      val key = TopicScopeKey(topic.id, scopeId, mode)
      val activeStream = synchronized(lock) {
        val acquired = acquireStream(topic, scopeId, subscriptionScope, mode)
        if (acquired != null) {
          activeUpstreamCollectors++
          activeUpstreamByScope[scopeId] = (activeUpstreamByScope[scopeId] ?: 0) + 1
        }
        acquired
      } ?: return@flow

      val upstreamReleased = AtomicBoolean(false)
      fun releaseUpstream() {
        if (!upstreamReleased.compareAndSet(false, true)) return
        releaseStream(key, activeStream)
        synchronized(lock) {
          activeUpstreamCollectors--
          check(activeUpstreamCollectors >= 0) { "Active upstream collector count underflow" }
          val remaining = (activeUpstreamByScope[scopeId] ?: 1) - 1
          if (remaining == 0) activeUpstreamByScope.remove(scopeId)
          else activeUpstreamByScope[scopeId] = remaining
        }
      }

      try {
        coroutineScope {
          val pendingEvents = Channel<EventEnvelope<T>>(Channel.RENDEZVOUS)
          val deliveryAcks = Channel<Unit>(Channel.RENDEZVOUS)
          val eventJob = launch(start = CoroutineStart.UNDISPATCHED) {
            activeStream.events.collect { envelope ->
              EventValidation.validateEnvelope(topic, envelope)
              pendingEvents.send(envelope)
              deliveryAcks.receive()
            }
          }
          // The close watcher releases bus-owned subscription accounting immediately even if
          // the caller is currently processing an event. It never cancels the caller's Job.
          val closeWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
            activeStream.closedSignal.await()
            eventJob.cancel()
            releaseUpstream()
          }

          try {
            var collecting = true
            while (collecting) {
              collecting = select {
                pendingEvents.onReceiveCatching { result ->
                  val envelope = result.getOrNull()
                  if (envelope == null) {
                    false
                  } else {
                    // This is a direct flow emission, not a channelFlow hand-off. The
                    // acknowledgement is sent only after the caller's collector returns,
                    // so the upstream SharedFlow collector cannot consume another buffered
                    // event while downstream processing is still in progress.
                    emit(envelope)
                    select {
                      deliveryAcks.onSend(Unit) { true }
                      activeStream.closedSignal.onAwait { false }
                    }
                  }
                }
                activeStream.closedSignal.onAwait {
                  eventJob.cancel()
                  false
                }
                eventJob.onJoin { false }
              }
            }
          } finally {
            closeWatcher.cancelAndJoin()
            eventJob.cancelAndJoin()
            pendingEvents.cancel()
            deliveryAcks.cancel()
          }
        }
      } finally {
        releaseUpstream()
      }
    }
  }

  /**
   * Returns aggregate diagnostic counters for this bus.
   *
   * Scope identities are accepted only to aggregate the per-scope publisher leases; they are
   * never returned or retained. Reads are best-effort and are not an atomic admission snapshot.
   */
  override fun snapshot(scopeIds: Collection<ScopeId>): CoreEventBusSnapshot {
    require(scopeIds.size <= CoreEventBusDiagnostics.MAX_SCOPE_IDS) {
      "scope count exceeds the Core diagnostics bound"
    }
    val seenScopes = HashSet<ScopeId>(scopeIds.size)
    var publishers = 0L
    for (scopeId in scopeIds) {
      require(seenScopes.add(scopeId)) { "scope IDs must be unique" }
      val count = activePublisherCount(scopeId).toLong()
      publishers = if (Long.MAX_VALUE - publishers < count) Long.MAX_VALUE else publishers + count
    }
    return CoreEventBusSnapshot(
      activeUpstreamCollectors = activeUpstreamCount,
      activePartitions = activePartitionCount,
      retainedSequenceCounters = retainedSequenceCount,
      activePublishers = publishers,
      backpressureRejections = backpressureRejections.get(),
      backpressureTimeouts = 0L,
      droppedEvents = 0L,
    )
  }

  /** Active collectors in the exact topic/scope partition; not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(topic: EventTopic<T>, scopeId: ScopeId): Int {
    val stream = synchronized(lock) {
      @Suppress("UNCHECKED_CAST")
      streams[TopicScopeKey(topic.id, scopeId, EventScopeMatcher.Mode.EXACT)] as? TopicStream<T>
    } ?: return 0
    return stream.events.subscriptionCount.value
  }

  /** Active collectors in an explicitly scoped partition; not a processing acknowledgement. */
  public fun <T : Event> subscriberCount(
    topic: EventTopic<T>,
    scope: EventScope,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
  ): Int {
    val stream = synchronized(lock) {
      @Suppress("UNCHECKED_CAST")
      streams[TopicScopeKey(topic.id, scope.id, mode)] as? TopicStream<T>
    } ?: return 0
    return stream.events.subscriptionCount.value
  }

  /** Number of upstream cold-flow collections currently attached to this bus. */
  public val activeUpstreamCount: Int
    get() = synchronized(lock) { activeUpstreamCollectors }

  /**
   * Number of in-flight publishers targeting [scopeId], including publishers waiting for a
   * partition mutex or bounded-buffer capacity. This is a lifecycle diagnostic, not a delivery
   * acknowledgement.
   */
  public fun activePublisherCount(scopeId: ScopeId): Int =
    synchronized(lock) { activePublishersByScope[scopeId] ?: 0 }

  /** Number of live topic/scope/mode partitions owned by [scopeId]. */
  public fun activePartitionCount(scopeId: ScopeId): Int =
    synchronized(lock) { activePartitionsByScope[scopeId] ?: 0 }

  /** Number of retained sequence counters owned by [scopeId]. */
  public fun retainedSequenceCount(scopeId: ScopeId): Int =
    synchronized(lock) { sequenceKeysByScope[scopeId]?.size ?: 0 }

  /** Number of live topic/scope/mode partitions. */
  public val activePartitionCount: Int
    get() = synchronized(lock) { streams.size }

  /** Backwards-compatible method form for callers that prefer an explicit query. */
  public fun activePartitionCount(): Int = activePartitionCount

  /** Number of retained per-partition sequence counters awaiting their scope owner release. */
  public val retainedSequenceCount: Int
    get() = synchronized(lock) { sequenceCounters.size }

  /**
   * Releases all retained partition sequence state owned by [scopeId].
   *
   * Returns false while an upstream collection, in-flight publisher, or live partition for the
   * scope is active. The owner can reclaim sequence state only after all publishers have unwound.
   * The operation is idempotent; releasing an unknown or already released scope succeeds.
   */
  public fun releaseScope(scopeId: ScopeId): Boolean = synchronized(lock) {
    if ((activeUpstreamByScope[scopeId] ?: 0) > 0) return@synchronized false
    if ((activePublishersByScope[scopeId] ?: 0) > 0) return@synchronized false
    if ((activePartitionsByScope[scopeId] ?: 0) > 0) return@synchronized false

    // Remove only this owner's keys. A global scan would make teardown cost depend on unrelated
    // workspaces/projects/documents retained by the same application-level bus.
    sequenceKeysByScope.remove(scopeId)?.forEach { key -> sequenceCounters.remove(key) }
    true
  }

  override fun close() {
    val toClose = synchronized(lock) {
      if (closed) return
      closed = true
      val active = streams.values.toList()
      streams.clear()
      schemas.clear()
      topicPartitionCounts.clear()
      sequenceCounters.clear()
      sequenceKeysByScope.clear()
      activePartitionsByScope.clear()
      active
    }

    // Wake suspended publishers before taking the registry writer lock to tear down routing
    // metadata. Registry cleanup is independent of the close signal and remains idempotent with
    // collectors concurrently releasing their registration leases.
    toClose.forEach { stream ->
      // Complete the state signal first so a cancelled emission can distinguish bus shutdown
      // from caller cancellation and translate it to a CLOSED delivery result.
      stream.closedSignal.complete(Unit)
      stream.activeEmission?.cancel()
    }
    // Also covers the close/register race where an emitter was created after the stream
    // snapshot but before its publisher observed the completed close signal.
    emissionOwner.cancel()
    subscriptions.clear()
  }

  private suspend fun <T : Event> emitUnlessClosed(
    stream: TopicStream<T>,
    envelope: EventEnvelope<T>,
  ): Boolean {
    val acceptedImmediately = synchronized(lock) {
      if (closed) return false
      stream.events.tryEmit(envelope)
    }
    if (acceptedImmediately) return true
    if (stream.closedSignal.isCompleted) return false

    // The emitter belongs to the bus lifetime, not the publisher Job. A child of a local
    // coroutineScope would make that scope wait for SharedFlow.emit to finish even after close
    // selected the shutdown signal. The bus-owned SupervisorJob lets close release publishers
    // immediately while still cancelling every in-flight emitter.
    val emitterScope = CoroutineScope(currentCoroutineContext().minusKey(Job) + emissionOwner)
    val emission = emitterScope.async(start = CoroutineStart.UNDISPATCHED) {
      stream.events.emit(envelope)
      true
    }
    stream.activeEmission = emission
    // Close may race between the state check and registration of the active emitter.
    if (stream.closedSignal.isCompleted) emission.cancel()
    return try {
      try {
        select {
          // Prefer an emission that has already completed before shutdown became observable.
          // If shutdown cancelled the emitter, onAwait throws and the close-aware catch below
          // translates only that bus-owned cancellation into CLOSED.
          emission.onAwait { it }
          stream.closedSignal.onAwait { false }
        }
      } catch (cancelled: CancellationException) {
        // Caller cancellation wins even if bus shutdown races with cancellation delivery.
        currentCoroutineContext().ensureActive()
        if (!stream.closedSignal.isCompleted) throw cancelled
        false
      }
    } finally {
      if (stream.activeEmission === emission) stream.activeEmission = null
      if (!emission.isCompleted) {
        emission.cancel()
        // On shutdown the bus owner has already cancelled the emitter. Do not join it here:
        // SharedFlow's suspended emitter must not keep the caller's publish mutex or Job alive.
        if (!stream.closedSignal.isCompleted) emission.cancelAndJoin()
      }
    }
  }

  private fun <T : Event> acquireStream(
    topic: EventTopic<T>,
    scopeId: ScopeId,
    scope: EventScope?,
    mode: EventScopeMatcher.Mode,
  ): TopicStream<T>? = synchronized(lock) {
    if (closed) return@synchronized null
    validateSchema(topic)

    val key = TopicScopeKey(topic.id, scopeId, mode)
    val existing = streams[key]
    if (existing != null) {
      require(existing.eventClass == topic.eventClass && existing.schemaVersion == topic.schemaVersion) {
        "Topic id '${topic.id}' is already registered for ${existing.eventClass.name} " +
          "schema ${existing.schemaVersion}, not ${topic.eventClass.name} schema ${topic.schemaVersion}"
      }
      @Suppress("UNCHECKED_CAST")
      val typed = existing as TopicStream<T>
      if (scope != null && mode == EventScopeMatcher.Mode.EXACT) {
        if (typed.topologyRegistration == null) {
          typed.topologyRegistration = subscriptions.registerTopology(topic.id, scope)
        } else {
          subscriptions.validateScopeTopology(topic.id, scope)
        }
      }
      typed.activeCollectors++
      return@synchronized typed
    }

    TopicStream(
      eventClass = topic.eventClass,
      schemaVersion = topic.schemaVersion,
      mode = mode,
      scopeId = scopeId,
      initialSequence = sequenceCounters[key] ?: 0L,
      policy = bufferPolicy,
    ).also {
      it.activeCollectors = 1
      try {
        if (scope != null && mode == EventScopeMatcher.Mode.EXACT) {
          it.topologyRegistration = subscriptions.registerTopology(topic.id, scope)
        }
        it.registration = if (mode == EventScopeMatcher.Mode.EXACT) {
          subscriptions.registerExact(topic.id, scopeId, it)
        } else {
          subscriptions.register(topic.id, checkNotNull(scope), mode, it)
        }
        incrementActivePartitionLocked(scopeId)
        streams[key] = it
        topicPartitionCounts[topic.id] = (topicPartitionCounts[topic.id] ?: 0) + 1
      } catch (failure: Throwable) {
        it.registration?.close()
        it.topologyRegistration?.close()
        if ((topicPartitionCounts[topic.id] ?: 0) == 0) schemas.remove(topic.id)
        throw failure
      }
    }
  }

  private fun <T : Event> isClosedForTopic(topic: EventTopic<T>): Boolean = synchronized(lock) {
    if (closed) return@synchronized true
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
    false
  }

  private fun <T : Event> validateSchema(topic: EventTopic<T>) {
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

  private fun releaseStream(key: TopicScopeKey, stream: TopicStream<*>) {
    synchronized(lock) {
      check(stream.activeCollectors > 0) { "Active stream collector count underflow" }
      stream.activeCollectors--
      if (!closed && stream.activeCollectors == 0 && stream.activePublishers == 0) {
        evictStreamLocked(key, stream)
      }
    }
  }

  /**
   * Releases a partition only after both its upstream collectors and publisher leases are gone.
   *
   * A publisher may hold an immutable routing snapshot after the final collector begins
   * cancellation. Keeping the partition/schema registration until that publisher unwinds prevents
   * a second schema from being admitted while the old partition is still executing.
   * Must be called while [lock] is held.
   */
  private fun evictStreamLocked(key: TopicScopeKey, stream: TopicStream<*>) {
    if (streams[key] !== stream) return
    streams.remove(key)
    decrementActivePartitionLocked(key.scopeId)
    stream.registration?.close()
    stream.topologyRegistration?.close()
    val remainingPartitions = (topicPartitionCounts[key.topicId] ?: 1) - 1
    if (remainingPartitions == 0) {
      topicPartitionCounts.remove(key.topicId)
      schemas.remove(key.topicId)
    } else {
      topicPartitionCounts[key.topicId] = remainingPartitions
    }
  }

  /** Must be called while [lock] is held. */
  private fun retainSequenceCounterLocked(key: TopicScopeKey, nextSequence: Long) {
    sequenceCounters[key] = nextSequence
    sequenceKeysByScope.getOrPut(key.scopeId) { HashSet() }.add(key)
  }

  /** Must be called while [lock] is held. */
  private fun incrementActivePartitionLocked(scopeId: ScopeId) {
    val active = activePartitionsByScope[scopeId] ?: 0
    check(active < Int.MAX_VALUE) {
      "Active partition count exhausted for scope " + scopeId
    }
    activePartitionsByScope[scopeId] = active + 1
  }

  /** Must be called while [lock] is held. */
  private fun decrementActivePartitionLocked(scopeId: ScopeId) {
    val active = activePartitionsByScope[scopeId]
      ?: error("Missing active partition count for scope " + scopeId)
    check(active > 0) { "Active partition count underflow for scope " + scopeId }
    if (active == 1) activePartitionsByScope.remove(scopeId)
    else activePartitionsByScope[scopeId] = active - 1
  }

  private fun validateEventScope(eventScope: EventScope, metadata: EventMetadata) {
    require(metadata.scopeId == eventScope.id) {
      "Event metadata scopeId '${metadata.scopeId.value}' does not match event scope '${eventScope.id.value}'"
    }
  }

  /**
   * Acquires a scope-owned publisher lease only while the stream is still the live partition.
   * An older immutable Registry snapshot may outlive the final collector; checking current
   * stream identity prevents that stale snapshot from publishing through an evicted partition.
   */
  private fun beginPublish(topicId: String, stream: TopicStream<*>): Boolean =
    synchronized(lock) {
      if (closed || stream.activeCollectors == 0) return@synchronized false
      val key = TopicScopeKey(topicId, stream.scopeId, stream.mode)
      if (streams[key] !== stream) return@synchronized false
      val active = activePublishersByScope[stream.scopeId] ?: 0
      check(active < Int.MAX_VALUE && stream.activePublishers < Int.MAX_VALUE) {
        "Active publisher count exhausted for scope " + stream.scopeId
      }
      activePublishersByScope[stream.scopeId] = active + 1
      stream.activePublishers++
      true
    }

  /** Releases a publisher lease after admission, rejection or cancellation has fully unwound. */
  private fun endPublish(topicId: String, stream: TopicStream<*>) {
    synchronized(lock) {
      val active = activePublishersByScope[stream.scopeId]
        ?: error("Missing publisher lease for scope " + stream.scopeId)
      check(active > 0) { "Active publisher count underflow for scope " + stream.scopeId }
      check(stream.activePublishers > 0) { "Partition publisher lease count underflow" }
      if (active == 1) activePublishersByScope.remove(stream.scopeId)
      else activePublishersByScope[stream.scopeId] = active - 1
      stream.activePublishers--
      if (!closed && stream.activeCollectors == 0 && stream.activePublishers == 0) {
        evictStreamLocked(
          TopicScopeKey(topicId, stream.scopeId, stream.mode),
          stream,
        )
      }
    }
  }

  private fun activeSubscriberCount(stream: TopicStream<*>): Int =
    synchronized(lock) {
      if (closed) 0 else stream.events.subscriptionCount.value
    }

  private fun isClosed(): Boolean = synchronized(lock) { closed }

  private fun mapLegacyResult(result: ScopedDeliveryResult): DeliveryResult =
    when (result) {
      is ScopedDeliveryResult.Accepted -> DeliveryResult.Accepted(result.subscriberCount)
      is ScopedDeliveryResult.PartiallyAccepted ->
        error("Exact-scope EventPublisher routing cannot produce a partial fan-out result")
      ScopedDeliveryResult.NoSubscribers -> DeliveryResult.NoSubscribers
      is ScopedDeliveryResult.Rejected -> DeliveryResult.Rejected(result.reason)
    }

  private data class TopicScopeKey(
    val topicId: String,
    val scopeId: ScopeId,
    val mode: EventScopeMatcher.Mode,
  )

  private data class TopicSchema(
    val eventClass: Class<out Event>,
    val schemaVersion: Int,
  )

  private class TopicStream<T : Event>(
    val eventClass: Class<T>,
    val schemaVersion: Int,
    val mode: EventScopeMatcher.Mode,
    val scopeId: ScopeId,
    initialSequence: Long,
    policy: BufferPolicy,
  ) {
    val events = MutableSharedFlow<EventEnvelope<T>>(
      replay = 0,
      extraBufferCapacity = policy.capacity,
    )
    val publishMutex = Mutex()
    val closedSignal = CompletableDeferred<Unit>()
    @Volatile
    var activeEmission: Job? = null
    var activeCollectors: Int = 0
    var activePublishers: Int = 0
    var registration: SubscriptionRegistration? = null
    var topologyRegistration: SubscriptionRegistration? = null
    private var nextSequence: Long = initialSequence

    fun nextSequence(): EventSequence {
      check(nextSequence < Long.MAX_VALUE) { "Event sequence exhausted for partition" }
      return EventSequence(nextSequence)
    }

    fun advanceSequence() {
      check(nextSequence < Long.MAX_VALUE) { "Event sequence exhausted for partition" }
      nextSequence++
    }

    fun currentSequence(): Long = nextSequence
  }
}

/**
 * Validates delivery options against the guarantees implemented by [InMemoryEventBus].
 *
 * Keeping this conversion at construction time makes the policy immutable for every topic/scope
 * partition owned by the bus and prevents runtime partition configuration drift.
 */
private fun EventDeliveryOptions.toInMemoryBufferPolicy(): BufferPolicy {
  require(mode == DeliveryMode.BROADCAST) {
    "InMemoryEventBus requires BROADCAST delivery mode"
  }
  require(
    reliability == ReliabilityLevel.EPHEMERAL || reliability == ReliabilityLevel.ORDERED,
  ) {
    "InMemoryEventBus supports EPHEMERAL or per-partition ORDERED reliability"
  }
  require(overflow == OverflowPolicy.SUSPEND) {
    "InMemoryEventBus only supports SUSPEND overflow"
  }
  require(backpressure == BackpressurePolicy.SUSPEND) {
    "InMemoryEventBus only supports suspending producer backpressure"
  }
  require(replay == 0) {
    "InMemoryEventBus does not support replay"
  }
  return BufferPolicy(bufferCapacity)
}


private fun incrementSaturated(counter: AtomicLong) {
  counter.updateAndGet { current -> if (current == Long.MAX_VALUE) current else current + 1L }
}
