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
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicLongArray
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
 * Measures scoped fan-out across independent ancestor partitions.
 *
 * Every node in one immutable scope chain owns a SELF_AND_DESCENDANTS subscription. Publishing
 * at the leaf must therefore admit the event to every ancestor partition, each with its own
 * bounded SharedFlow and collector set. The benchmark waits for every collector receipt so
 * buffer growth cannot silently turn a sustained run into an admission-only measurement.
 */
public class ScopedPartitionEventBusBenchmarkSupport(
  private val hierarchyDepth: Int,
  private val collectorsPerPartition: Int,
) {
  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<ScopedBenchmarkEvent>
  private lateinit var collectorJob: Job
  private lateinit var scopes: List<EventScope>
  private lateinit var receipts: AtomicLongArray
  private val nextEventId = AtomicLong()
  private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val totalCollectorCount: Int
    get() = hierarchyDepth * collectorsPerPartition

  public fun setUp() {
    require(hierarchyDepth > 0) { "hierarchyDepth must be positive" }
    require(collectorsPerPartition > 0) { "collectorsPerPartition must be positive" }

    bus = InMemoryEventBus(BufferPolicy(capacity = BUFFER_CAPACITY))
    topic = EventTopic.of("benchmark.scoped-partition-fanout")
    scopes = createScopeHierarchy(hierarchyDepth)
    receipts = AtomicLongArray(totalCollectorCount)

    collectorJob = collectorScope.launch {
      var collectorIndex = 0
      scopes.forEach { scope ->
        repeat(collectorsPerPartition) {
          val index = collectorIndex++
          launch {
            bus.eventsScoped(
              topic = topic,
              subscriptionScope = scope,
              mode = EventScopeMatcher.Mode.SELF_AND_DESCENDANTS,
            ).collect {
              receipts.incrementAndGet(index)
            }
          }
        }
      }
    }

    runBlocking {
      withTimeout(READY_TIMEOUT_MILLIS) {
        while (scopes.any { scope ->
            bus.subscriberCount(topic, scope, EventScopeMatcher.Mode.SELF_AND_DESCENDANTS) !=
              collectorsPerPartition
          }
        ) {
          yield()
        }
      }
    }
  }

  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(CLEANUP_TIMEOUT_MILLIS) {
        collectorJob.cancelAndJoin()
        collectorScope.coroutineContext[Job]?.cancelAndJoin()
      }
    }
  }

  /** One leaf publication followed by receipt verification at every matching partition. */
  public fun publishToEveryAncestorPartition(): Int = runBlocking {
    val eventId = nextEventId.getAndIncrement()
    val leaf = scopes.last()
    val result = bus.publishScoped(
      topic = topic,
      event = ScopedBenchmarkEvent(eventId),
      eventScope = leaf,
      metadata = EventMetadata(
        source = SOURCE,
        scopeId = ScopeId(leaf.id.value),
      ),
    )
    check(result == ScopedDeliveryResult.Accepted(totalCollectorCount)) {
      "Expected scoped admission to $totalCollectorCount collectors across " +
        "$hierarchyDepth partitions, received $result"
    }

    val expectedReceipts = eventId + 1L
    withTimeout(RECEIPT_TIMEOUT_MILLIS) {
      while (!allCollectorsReceived(expectedReceipts)) {
        yield()
      }
    }
    1
  }

  private fun allCollectorsReceived(expectedCount: Long): Boolean {
    for (index in 0 until totalCollectorCount) {
      if (receipts.get(index) < expectedCount) return false
    }
    return true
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
        id = "jmh-scoped-partition-$index",
        type = type,
        parent = parent,
      )
      result += scope
      parent = scope
    }
    return result
  }

  private data class ScopedBenchmarkEvent(val id: Long) : Event

  private companion object {
    const val SOURCE = "flow-event-jmh-scoped"
    const val BUFFER_CAPACITY = 8_192
    const val READY_TIMEOUT_MILLIS = 10_000L
    const val RECEIPT_TIMEOUT_MILLIS = 30_000L
    const val CLEANUP_TIMEOUT_MILLIS = 10_000L
  }
}
