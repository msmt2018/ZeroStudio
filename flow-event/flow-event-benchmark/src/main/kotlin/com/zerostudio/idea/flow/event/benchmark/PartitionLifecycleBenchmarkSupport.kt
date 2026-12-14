package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/**
 * Measures partition-registry scale while repeatedly creating and releasing short-lived scopes.
 *
 * Stable collectors keep [backgroundPartitionCount] independent partitions registered. Each
 * measured cycle adds one ephemeral partition, publishes one event through it, waits for the
 * exact collector receipt, cancels that collector, and explicitly releases its retained sequence
 * state. The fixture asserts that active partitions, upstream collections, and retained sequence
 * counters return to their stable baseline after every cycle.
 *
 * The support is intentionally self-contained: every JMH state owns its bus and coroutine tree,
 * and teardown closes the bus before joining all collector jobs.
 */
public class PartitionLifecycleBenchmarkSupport(
  private val backgroundPartitionCount: Int,
) {
  private val nextEventId = AtomicLong()
  private val nextScopeId = AtomicLong()
  private val ownerJob = SupervisorJob()
  private val ownerScope = CoroutineScope(ownerJob + Dispatchers.Default)

  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<PartitionLifecycleEvent>
  private lateinit var stableScopes: List<ScopeId>
  private lateinit var stableCollectors: List<Job>

  public fun setUp() {
    require(backgroundPartitionCount in MIN_PARTITIONS..MAX_PARTITIONS) {
      "backgroundPartitionCount must be between $MIN_PARTITIONS and $MAX_PARTITIONS"
    }

    bus = InMemoryEventBus(BufferPolicy(capacity = BUFFER_CAPACITY))
    topic = EventTopic.of(TOPIC_ID)
    stableScopes = List(backgroundPartitionCount) { index ->
      ScopeId("jmh-partition-lifecycle-stable-$index")
    }
    stableCollectors = stableScopes.map { scopeId ->
      ownerScope.launch {
        bus.events(topic, scopeId).collect {
          error("Stable partition $scopeId received an event addressed to an ephemeral scope")
        }
      }
    }

    runBlocking {
      withTimeout(SETUP_TIMEOUT_MILLIS) {
        while (stableScopes.any { bus.subscriberCount(topic, it) != 1 }) {
          yield()
        }
      }
    }
    check(bus.activePartitionCount == backgroundPartitionCount) {
      "Expected $backgroundPartitionCount stable partitions, found ${bus.activePartitionCount}"
    }
    check(bus.activeUpstreamCount == backgroundPartitionCount) {
      "Expected $backgroundPartitionCount stable upstreams, found ${bus.activeUpstreamCount}"
    }
    check(bus.retainedSequenceCount == 0) {
      "Stable setup must not retain sequence counters"
    }
  }

  /**
   * Creates one temporary partition, verifies one delivery, then releases all scope-owned state.
   *
   * This method is safe for concurrent JMH callers only when each caller owns a separate support
   * instance. The benchmark uses thread-scoped JMH state to preserve that ownership rule.
   */
  public fun createPublishAndReleasePartition(): Int = runBlocking {
    val eventId = nextEventId.getAndIncrement()
    val scopeId = ScopeId("jmh-partition-lifecycle-ephemeral-${nextScopeId.getAndIncrement()}")
    val receipt = CompletableDeferred<Long>()
    val collector = ownerScope.launch {
      bus.events(topic, scopeId).collect { envelope ->
        check(receipt.complete(envelope.payload.id)) {
          "Ephemeral partition delivered more than one event for scope $scopeId"
        }
      }
    }

    var scopeReleased = false
    try {
      withTimeout(OPERATION_TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != 1) yield()
      }

      val result = bus.publish(
        topic = topic,
        event = PartitionLifecycleEvent(eventId),
        metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
      )
      check(result == DeliveryResult.Accepted(1)) {
        "Expected one ephemeral collector to accept event $eventId, received $result"
      }
      check(withTimeout(OPERATION_TIMEOUT_MILLIS) { receipt.await() } == eventId) {
        "Ephemeral partition receipt did not match event $eventId"
      }

      collector.cancelAndJoin()
      awaitStableBaseline()
      check(bus.activePublisherCount(scopeId) == 0) {
        "Scope $scopeId retained an in-flight publisher after collector shutdown"
      }
      check(bus.releaseScope(scopeId)) {
        "Scope $scopeId retained active upstream, publisher or partition state after collector shutdown"
      }
      scopeReleased = true
      check(bus.retainedSequenceCount == 0) {
        "Scope $scopeId sequence state was not released"
      }
      return@runBlocking 1
    } finally {
      if (!collector.isCompleted) collector.cancelAndJoin()
      if (!scopeReleased) {
        // Best-effort cleanup preserves the original operation failure while ensuring that
        // failed samples do not leave a live collector attached to the shared benchmark bus.
        withTimeout(CLEANUP_TIMEOUT_MILLIS) {
          while (bus.subscriberCount(topic, scopeId) != 0) yield()
        }
        check(bus.activePublisherCount(scopeId) == 0) {
          "Cleanup left an in-flight publisher for scope $scopeId"
        }
        bus.releaseScope(scopeId)
      }
    }
  }

  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(CLEANUP_TIMEOUT_MILLIS) {
        stableCollectors.forEach { it.cancelAndJoin() }
        ownerJob.cancelAndJoin()
      }
    }
    check(bus.activePartitionCount == 0) {
      "Bus teardown retained ${bus.activePartitionCount} active partitions"
    }
    check(bus.activeUpstreamCount == 0) {
      "Bus teardown retained ${bus.activeUpstreamCount} upstream collections"
    }
  }

  private suspend fun awaitStableBaseline() {
    withTimeout(OPERATION_TIMEOUT_MILLIS) {
      while (
        bus.activePartitionCount != backgroundPartitionCount ||
        bus.activeUpstreamCount != backgroundPartitionCount
      ) {
        yield()
      }
    }
  }

  private data class PartitionLifecycleEvent(val id: Long) : Event

  private companion object {
    const val SOURCE = "flow-event-jmh-partition-lifecycle"
    const val TOPIC_ID = "benchmark.partition-lifecycle"
    const val BUFFER_CAPACITY = 8
    const val MIN_PARTITIONS = 1
    const val MAX_PARTITIONS = 128
    const val SETUP_TIMEOUT_MILLIS = 10_000L
    const val OPERATION_TIMEOUT_MILLIS = 10_000L
    const val CLEANUP_TIMEOUT_MILLIS = 10_000L
  }
}
