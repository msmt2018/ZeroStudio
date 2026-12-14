package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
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
 * Lifecycle and coroutine implementation behind the Java JMH entry point.
 *
 * Keeping JMH annotations on Java benchmark methods lets the standard JMH annotation processor
 * generate BenchmarkList without requiring a Kotlin annotation-processing plugin.
 */
public class InMemoryEventBusBenchmarkSupport(
  private val subscriberCount: Int,
) {
  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<BenchmarkEvent>
  private lateinit var collectorJob: Job
  private lateinit var receipts: AtomicLongArray
  private val nextEventId = AtomicLong()
  private val scopeId = ScopeId("jmh-in-memory-event-bus")
  private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  public fun setUp() {
    require(subscriberCount > 0) { "subscriberCount must be positive" }
    bus = InMemoryEventBus(BufferPolicy(capacity = BUFFER_CAPACITY))
    topic = EventTopic.of("benchmark.in-memory-bus")
    receipts = AtomicLongArray(subscriberCount)
    collectorJob = collectorScope.launch {
      repeat(subscriberCount) { collectorIndex ->
        launch {
          bus.events(topic, scopeId).collect {
            receipts.incrementAndGet(collectorIndex)
          }
        }
      }
    }

    runBlocking {
      withTimeout(READY_TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != subscriberCount) {
          yield()
        }
      }
    }
  }

  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(READY_TIMEOUT_MILLIS) {
        collectorJob.cancelAndJoin()
        // The collector launch is a child of this dedicated parent. Cancel the parent as well
        // so the benchmark fixture releases its complete coroutine ownership tree.
        collectorScope.coroutineContext[Job]?.cancelAndJoin()
      }
    }
  }

  /** One thread-safe publication used by the shared-state contention benchmark. */
  public fun publishOne(): Int = runBlocking {
    val id = nextEventId.getAndIncrement()
    val result = bus.publish(
      topic = topic,
      event = BenchmarkEvent(id),
      metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
    )
    check(result == DeliveryResult.Accepted(subscriberCount)) {
      "Expected admission to all $subscriberCount subscribers, received $result"
    }
    1
  }

  /**
   * Measures one publish through admission and receipt by every independent collector.
   *
   * This operation is intended for JMH sample-time mode so the distribution includes
   * publisher coroutine bridging, routing, bounded-stream admission, fan-out and receipt.
   */
  public fun publishOneAndAwaitEveryCollector(): Int = runBlocking {
    val eventId = nextEventId.getAndIncrement()
    val result = bus.publish(
      topic = topic,
      event = BenchmarkEvent(eventId),
      metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
    )
    check(result == DeliveryResult.Accepted(subscriberCount)) {
      "Expected admission to all $subscriberCount subscribers, received $result"
    }

    val expectedReceiptCount = eventId + 1L
    withTimeout(RECEIPT_TIMEOUT_MILLIS) {
      while (!allCollectorsReceived(expectedReceiptCount)) {
        yield()
      }
    }
    1
  }

  /** Measures publish admission into the bounded in-memory broadcast stream. */
  public fun publishBatchAdmission(): Int = runBlocking {
    repeat(BATCH_SIZE) {
      val id = nextEventId.getAndIncrement()
      val result = bus.publish(
        topic = topic,
        event = BenchmarkEvent(id),
        metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
      )
      check(result == DeliveryResult.Accepted(subscriberCount)) {
        "Expected admission to all $subscriberCount subscribers, received $result"
      }
    }
    BATCH_SIZE
  }

  /**
   * Measures publish plus receipt by every independent collector in the partition.
   * Collector receipt is not an acknowledgement that application handler work completed.
   */
  public fun publishBatchAndAwaitEveryCollector(): Int = runBlocking {
    val expectedReceiptCount = nextEventId.get() + BATCH_SIZE
    repeat(BATCH_SIZE) {
      val id = nextEventId.getAndIncrement()
      val result = bus.publish(
        topic = topic,
        event = BenchmarkEvent(id),
        metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
      )
      check(result == DeliveryResult.Accepted(subscriberCount)) {
        "Expected admission to all $subscriberCount subscribers, received $result"
      }
    }

    withTimeout(RECEIPT_TIMEOUT_MILLIS) {
      while (!allCollectorsReceived(expectedReceiptCount)) {
        yield()
      }
    }
    BATCH_SIZE
  }

  private fun allCollectorsReceived(expectedCount: Long): Boolean {
    for (index in 0 until subscriberCount) {
      if (receipts.get(index) < expectedCount) return false
    }
    return true
  }

  private data class BenchmarkEvent(val id: Long) : Event

  private companion object {
    const val SOURCE = "flow-event-jmh"
    const val BATCH_SIZE = 64
    const val BUFFER_CAPACITY = 8_192
    const val READY_TIMEOUT_MILLIS = 10_000L
    const val RECEIPT_TIMEOUT_MILLIS = 30_000L
  }
}
