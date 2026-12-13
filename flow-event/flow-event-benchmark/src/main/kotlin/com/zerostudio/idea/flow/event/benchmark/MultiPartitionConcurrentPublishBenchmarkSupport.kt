package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/**
 * Concurrent publisher benchmark over independent hierarchical scope partitions.
 *
 * Every ancestor scope owns a separate SELF_AND_DESCENDANTS partition. Multiple publisher
 * threads publish from the leaf concurrently; each operation waits until every collector in
 * every matching partition has received that exact event. This prevents buffer accumulation
 * and prevents a later event's receipt from masking a missing earlier event.
 *
 * JMH disables event-ID retention. Deterministic tests enable it and verify the exact event set
 * observed by every collector.
 */
public class MultiPartitionConcurrentPublishBenchmarkSupport(
  private val hierarchyDepth: Int,
  private val collectorsPerPartition: Int,
  private val recordEventIds: Boolean = false,
) {
  private val totalCollectorCount: Int
    get() = hierarchyDepth * collectorsPerPartition

  private val nextEventId = AtomicLong()
  private val receiptBarriers = ConcurrentHashMap<Long, ReceiptBarrier>()
  private val receivedEventIds: Array<MutableSet<Long>>? =
    if (recordEventIds) {
      Array(totalCollectorCount) { ConcurrentHashMap.newKeySet<Long>() }
    } else {
      null
    }
  private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<ConcurrentScopedEvent>
  private lateinit var scopes: List<EventScope>
  private lateinit var collectorJob: Job

  public fun setUp() {
    require(hierarchyDepth in MIN_HIERARCHY_DEPTH..MAX_HIERARCHY_DEPTH) {
      "hierarchyDepth must be between " + MIN_HIERARCHY_DEPTH + " and " + MAX_HIERARCHY_DEPTH
    }
    require(collectorsPerPartition in MIN_COLLECTORS_PER_PARTITION..MAX_COLLECTORS_PER_PARTITION) {
      "collectorsPerPartition must be between " + MIN_COLLECTORS_PER_PARTITION +
        " and " + MAX_COLLECTORS_PER_PARTITION
    }
    require(totalCollectorCount in 1..MAX_TRACKED_COLLECTORS) {
      "The receipt barrier supports at most " + MAX_TRACKED_COLLECTORS + " collectors"
    }

    bus = InMemoryEventBus(BufferPolicy(capacity = BUFFER_CAPACITY))
    topic = EventTopic.of(TOPIC_ID)
    scopes = createScopeHierarchy(hierarchyDepth)

    collectorJob = collectorScope.launch {
      var collectorIndex = 0
      scopes.forEach { subscriptionScope ->
        repeat(collectorsPerPartition) {
          val index = collectorIndex++
          launch {
            bus.eventsScoped(
              topic = topic,
              subscriptionScope = subscriptionScope,
              mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
            ).collect { envelope ->
              receivedEventIds?.get(index)?.let { ids ->
                check(ids.add(envelope.payload.id)) {
                  "Collector " + index + " received duplicate event " + envelope.payload.id
                }
              }
              val barrier = receiptBarriers[envelope.payload.id]
                ?: error("Received event " + envelope.payload.id + " without an active publisher")
              barrier.acknowledge(totalCollectorCount)
            }
          }
        }
      }
    }

    runBlocking {
      withTimeout(READY_TIMEOUT_MILLIS) {
        while (scopes.any { subscriptionScope ->
            bus.subscriberCount(
              topic,
              subscriptionScope,
              EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
            ) != collectorsPerPartition
          }
        ) {
          yield()
        }
      }
    }
  }

  /** Safe for concurrent invocation by multiple JMH worker threads. */
  public fun publishOneAndAwaitEveryCollector(): Int = runBlocking {
    publishOneAndAwaitEveryCollectorSuspending()
  }

  /** Deterministic concurrent-publisher workload used by bounded correctness tests. */
  public fun publishConcurrently(publisherCount: Int, eventsPerPublisher: Int): Int = runBlocking {
    require(publisherCount > 0) { "publisherCount must be positive" }
    require(eventsPerPublisher > 0) { "eventsPerPublisher must be positive" }
    coroutineScope {
      repeat(publisherCount) {
        launch(Dispatchers.Default) {
          repeat(eventsPerPublisher) {
            publishOneAndAwaitEveryCollectorSuspending()
          }
        }
      }
    }
    publisherCount * eventsPerPublisher
  }

  /** Exact per-collector event identities, available only when test recording is enabled. */
  public fun receivedEventIdsByCollector(): List<Set<Long>> {
    val identities = checkNotNull(receivedEventIds) {
      "Event identity recording is disabled for this benchmark fixture"
    }
    return identities.map { it.toSet() }
  }

  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(CLEANUP_TIMEOUT_MILLIS) {
        collectorJob.cancelAndJoin()
        collectorScope.coroutineContext[Job]?.cancelAndJoin()
      }
    }
    receiptBarriers.clear()
  }

  private suspend fun publishOneAndAwaitEveryCollectorSuspending(): Int {
    val eventId = nextEventId.getAndIncrement()
    val barrier = ReceiptBarrier(totalCollectorCount)
    check(receiptBarriers.putIfAbsent(eventId, barrier) == null) {
      "Duplicate in-flight event identity " + eventId
    }

    var receivedByAll = false
    try {
      val leaf = scopes.last()
      val result = bus.publishScoped(
        topic = topic,
        event = ConcurrentScopedEvent(eventId),
        eventScope = leaf,
        metadata = EventMetadata(
          source = SOURCE,
          scopeId = ScopeId(leaf.id.value),
        ),
      )
      check(result == ScopedDeliveryResult.Accepted(totalCollectorCount)) {
        "Expected admission to " + totalCollectorCount + " collectors across " +
          hierarchyDepth + " partitions, received " + result
      }

      withTimeout(RECEIPT_TIMEOUT_MILLIS) {
        barrier.completed.await()
      }
      receivedByAll = true
      return 1
    } finally {
      // Keep incomplete barriers until teardown if an operation fails, so late collector
      // delivery cannot turn the original failure into an unrelated missing-barrier failure.
      if (receivedByAll) receiptBarriers.remove(eventId, barrier)
    }
  }

  private fun createScopeHierarchy(depth: Int): List<EventScope> {
    val result = ArrayList<EventScope>(depth)
    var parent: EventScope? = null
    repeat(depth) { index ->
      val type = when (index) {
        0 -> EventScopeType.APPLICATION
        1 -> EventScopeType.WORKSPACE
        2 -> EventScopeType.PROJECT
        3 -> EventScopeType.DOCUMENT
        4 -> EventScopeType.EDITOR_INSTANCE
        else -> EventScopeType.CUSTOM
      }
      val scope = EventScope.of(
        id = "jmh-concurrent-partition-" + index,
        type = type,
        parent = parent,
      )
      result += scope
      parent = scope
    }
    return result
  }

  private data class ConcurrentScopedEvent(val id: Long) : Event

  private class ReceiptBarrier(expectedReceipts: Int) {
    private val expected = expectedReceipts
    private val received = AtomicInteger()
    val completed = CompletableDeferred<Unit>()

    fun acknowledge(expectedReceipts: Int) {
      check(expectedReceipts == expected) { "Receipt barrier configuration changed" }
      val count = received.incrementAndGet()
      check(count <= expected) { "Received more than " + expected + " receipts for one event" }
      if (count == expected) completed.complete(Unit)
    }
  }

  private companion object {
    const val SOURCE = "flow-event-jmh-multi-partition"
    const val TOPIC_ID = "benchmark.multi-partition-concurrent-publish"
    const val BUFFER_CAPACITY = 8_192
    const val MIN_HIERARCHY_DEPTH = 1
    const val MAX_HIERARCHY_DEPTH = 8
    const val MIN_COLLECTORS_PER_PARTITION = 1
    const val MAX_COLLECTORS_PER_PARTITION = 4
    const val MAX_TRACKED_COLLECTORS = 63
    const val READY_TIMEOUT_MILLIS = 10_000L
    const val RECEIPT_TIMEOUT_MILLIS = 30_000L
    const val CLEANUP_TIMEOUT_MILLIS = 10_000L
  }
}
