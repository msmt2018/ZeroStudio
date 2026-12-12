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
import java.util.concurrent.TimeUnit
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
import org.openjdk.jmh.annotations.Benchmark
import org.openjdk.jmh.annotations.BenchmarkMode
import org.openjdk.jmh.annotations.Fork
import org.openjdk.jmh.annotations.Level
import org.openjdk.jmh.annotations.Measurement
import org.openjdk.jmh.annotations.OperationsPerInvocation
import org.openjdk.jmh.annotations.OutputTimeUnit
import org.openjdk.jmh.annotations.Param
import org.openjdk.jmh.annotations.Scope as JmhScope
import org.openjdk.jmh.annotations.Setup
import org.openjdk.jmh.annotations.State
import org.openjdk.jmh.annotations.TearDown
import org.openjdk.jmh.annotations.Warmup

/**
 * End-to-end in-memory bus benchmarks.
 *
 * Admission-only measurements stop when publish returns. Receipt measurements additionally wait
 * until every independent collector has observed the complete batch. Neither measurement treats
 * collector receipt as completion of arbitrary application handler work.
 */
@State(JmhScope.Thread)
@BenchmarkMode(org.openjdk.jmh.annotations.Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 8, time = 1)
@Fork(2)
public class InMemoryEventBusBenchmark {
  @Param("1", "8", "32")
  public var subscriberCount: Int = 1

  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<BenchmarkEvent>
  private lateinit var collectorScope: CoroutineScope
  private lateinit var collectorJob: Job
  private lateinit var receipts: AtomicLongArray
  private val nextEventId = AtomicLong()
  private val scopeId = ScopeId("jmh-in-memory-event-bus")
  private var collectorCount: Int = 0

  @Setup(Level.Trial)
  public fun setUp() {
    bus = InMemoryEventBus(BufferPolicy(capacity = BUFFER_CAPACITY))
    topic = EventTopic.of("benchmark.in-memory-bus")
    receipts = AtomicLongArray(subscriberCount)
    collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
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

  @TearDown(Level.Trial)
  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(READY_TIMEOUT_MILLIS) {
        collectorJob.cancelAndJoin()
      }
    }
  }

  /** Measures the full publish admission path for a fixed batch and bounded fan-out. */
  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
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
   * Measures publish plus delivery through each SharedFlow partition collector.
   *
   * The wait is deliberately included: this benchmark measures observable fan-out receipt,
   * unlike publishBatchAdmission which measures admission only.
   */
  @Benchmark
  @OperationsPerInvocation(BATCH_SIZE)
  public fun publishBatchAndAwaitEveryCollector(): Int = runBlocking {
    val firstEventId = nextEventId.get()
    val expectedReceiptCount = firstEventId + BATCH_SIZE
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
