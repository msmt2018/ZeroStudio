package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

/**
 * Deterministic saturated-partition fixture for shutdown and backpressure latency benchmarks.
 *
 * The first event is held inside the collector. Setup then fills all bounded in-flight capacity,
 * accounting for both the SharedFlow extra buffer and the downstream rendezvous hand-off, before
 * starting a publisher undispatched until it suspends in the bus admission path.
 * Each JMH invocation receives a fresh bus so samples cannot inherit queued work from prior runs.
 */
public class BackpressureLifecycleBenchmarkSupport {
  private val scopeId = ScopeId("jmh-backpressure-lifecycle")
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val handlerGate = CompletableDeferred<Unit>()
  private val firstHandlerEntered = CompletableDeferred<Unit>()
  private val blockedPublisherResult = CompletableDeferred<DeliveryResult>()
  private val receiptCount = java.util.concurrent.atomic.AtomicInteger()
  private val receivedEventIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
  private val expectedEventIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

  private lateinit var bus: InMemoryEventBus
  private lateinit var topic: EventTopic<BackpressureEvent>
  private lateinit var collectorJob: Job
  private lateinit var blockedPublisherJob: Job
  private var blockedEventId: Long = BLOCKED_EVENT_ID

  public fun setUp() {
    bus = InMemoryEventBus(BufferPolicy(capacity = 1))
    topic = EventTopic.of("benchmark.backpressure-lifecycle")
    collectorJob = scope.launch {
      bus.events(topic, scopeId).collect { envelope ->
        if (envelope.payload.id == FIRST_EVENT_ID) {
          firstHandlerEntered.complete(Unit)
          handlerGate.await()
        }
        receivedEventIds.add(envelope.payload.id)
        receiptCount.incrementAndGet()
      }
    }

    runBlocking {
      withTimeout(SETUP_TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != 1) yield()
      }
      publishSetupEvent(FIRST_EVENT_ID)
      expectedEventIds.add(FIRST_EVENT_ID)
      firstHandlerEntered.await()
      publishSetupEvent(SECOND_EVENT_ID)
      expectedEventIds.add(SECOND_EVENT_ID)

      // The bus has a rendezvous hand-off between SharedFlow and the downstream collector.
      // Therefore one event can be in that hand-off in addition to the configured SharedFlow
      // extra buffer. Fill by observing BUFFER_FULL instead of assuming a fixed event count.
      var nextEventId = BLOCKED_EVENT_ID
      var admittedEventCount = 2
      while (true) {
        val admission = bus.tryPublish(
          topic,
          BackpressureEvent(nextEventId),
          EventMetadata(source = SOURCE, scopeId = scopeId),
        )
        if (admission == DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)) break
        check(admission == DeliveryResult.Accepted(1)) {
          "Expected bounded setup admission or BUFFER_FULL, received $admission"
        }
        expectedEventIds.add(nextEventId)
        admittedEventCount++
        nextEventId++
        check(admittedEventCount <= MAX_SETUP_EVENTS) {
          "Backpressure setup exceeded the bounded in-flight event allowance"
        }
      }
      blockedEventId = nextEventId
      expectedEventIds.add(blockedEventId)

      // UNDISPATCHED starts the publisher on this thread until its first suspension. The
      // bounded probe loop then observes the actual mutex ownership without assuming that
      // dispatcher scheduling and SharedFlow admission become visible in the same instruction.
      blockedPublisherJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        blockedPublisherResult.complete(publish(blockedEventId))
      }

      check(blockedPublisherJob.isActive && !blockedPublisherResult.isCompleted) {
        "The publisher must remain suspended after the partition saturation setup"
      }
      check(bus.activePublisherCount(scopeId) == 1) {
        "The undispatched publisher must own exactly one scope lease before the contention probe"
      }
      val contentionProbe = bus.tryPublish(
        topic,
        BackpressureEvent(PROBE_EVENT_ID),
        EventMetadata(source = SOURCE, scopeId = scopeId),
      )
      check(contentionProbe == DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS)) {
        "Expected the in-flight publisher to own the partition mutex; received $contentionProbe"
      }
      check(bus.activePublisherCount(scopeId) == 1) {
        "The non-suspending contention probe leaked or released the blocked publisher lease"
      }
    }
  }

  /** Releases the slow handler and verifies receipt of every admitted event exactly once. */
  public fun releaseBackpressure(): Int = runBlocking {
    handlerGate.complete(Unit)
    val result = withTimeout(OPERATION_TIMEOUT_MILLIS) { blockedPublisherResult.await() }
    check(result == DeliveryResult.Accepted(1)) {
      "Expected blocked publish to be accepted after the consumer resumed, received $result"
    }
    check(bus.activePublisherCount(scopeId) == 0) {
      "Successful backpressure release left an active publisher lease"
    }
    val receiptsDrained = withTimeoutOrNull(OPERATION_TIMEOUT_MILLIS) {
      while (!receivedEventIds.containsAll(expectedEventIds)) yield()
      true
    } ?: false
    check(receiptsDrained) {
      "Timed out waiting for admitted event receipts; " +
        "missing=${expectedEventIds.filterNot(receivedEventIds::contains)}, " +
        "receivedCount=${receiptCount.get()}, expectedUniqueCount=${expectedEventIds.size}"
    }
    check(receivedEventIds.all(expectedEventIds::contains)) {
      "Collector received event IDs that were not admitted: " +
        receivedEventIds.filterNot(expectedEventIds::contains)
    }
    check(receiptCount.get() == expectedEventIds.size) {
      "Expected exactly one receipt for each admitted event ID; " +
        "expected=${expectedEventIds.size}, actual=${receiptCount.get()}"
    }
    1
  }

  /** Closes a saturated bus and measures how quickly its suspended publisher observes CLOSED. */
  public fun closeWhileBackpressured(): Int = runBlocking {
    bus.close()
    val result = withTimeout(OPERATION_TIMEOUT_MILLIS) { blockedPublisherResult.await() }
    check(result == DeliveryResult.Rejected(RejectionReason.CLOSED)) {
      "Expected bus shutdown to reject the suspended publisher as CLOSED, received $result"
    }
    check(bus.activePublisherCount(scopeId) == 0) {
      "Bus close left an active publisher lease"
    }
    1
  }

  /** Cancels the publisher owner and waits for its suspended emission child to terminate. */
  public fun cancelPublisherWhileBackpressured(): Int = runBlocking {
    blockedPublisherJob.cancelAndJoin()
    check(blockedPublisherJob.isCancelled) {
      "Expected caller cancellation to remain visible on the publisher Job"
    }
    check(bus.activePublisherCount(scopeId) == 0) {
      "Caller cancellation left an active publisher lease"
    }
    1
  }

  public fun tearDown() {
    bus.close()
    runBlocking {
      withTimeout(OPERATION_TIMEOUT_MILLIS) {
        blockedPublisherJob.cancelAndJoin()
        collectorJob.cancelAndJoin()
        scope.coroutineContext[Job]?.cancelAndJoin()
        check(bus.activePublisherCount(scopeId) == 0) {
          "Fixture teardown left an active publisher lease"
        }
      }
    }
  }

  private suspend fun publishSetupEvent(id: Long) {
    val result = publish(id)
    check(result == DeliveryResult.Accepted(1)) {
      "Expected setup event $id to be admitted to one collector, received $result"
    }
  }

  private suspend fun publish(id: Long): DeliveryResult = bus.publish(
    topic = topic,
    event = BackpressureEvent(id),
    metadata = EventMetadata(source = SOURCE, scopeId = scopeId),
  )

  private data class BackpressureEvent(val id: Long) : Event

  private companion object {
    const val SOURCE = "flow-event-jmh"
    const val FIRST_EVENT_ID = 1L
    const val SECOND_EVENT_ID = 2L
    const val BLOCKED_EVENT_ID = 3L
    const val MAX_SETUP_EVENTS = 8
    const val PROBE_EVENT_ID = Long.MIN_VALUE
    const val SETUP_TIMEOUT_MILLIS = 20_000L
    const val OPERATION_TIMEOUT_MILLIS = 20_000L
  }
}
