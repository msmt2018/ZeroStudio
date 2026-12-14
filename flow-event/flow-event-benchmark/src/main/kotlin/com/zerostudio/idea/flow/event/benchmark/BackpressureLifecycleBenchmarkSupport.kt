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
import kotlinx.coroutines.yield

/**
 * Deterministic rendezvous-backpressure fixture for shutdown and cancellation benchmarks.
 *
 * Every downstream receipt is held behind [handlerGate], not only the first receipt. This is
 * essential: releasing the channelFlow hand-off for a later event would otherwise reopen a
 * SharedFlow admission slot between the saturation probe and the measured publisher.
 *
 * Setup discovers the actual in-flight capacity across SharedFlow and the channelFlow hand-off
 * by issuing non-suspending admissions until BUFFER_FULL. It then starts the measured suspending
 * publisher while the consumer remains gated. No fixed hand-off depth or scheduler timing is
 * assumed.
 *
 * Every invocation owns a fresh bus and structured coroutine scope. Setup and teardown use
 * lifecycle counters and completion barriers; no fixed sleeps or detached jobs are used.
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
    bus = InMemoryEventBus(BufferPolicy.Rendezvous)
    topic = EventTopic.of("benchmark.backpressure-lifecycle")
    collectorJob = scope.launch {
      bus.events(topic, scopeId).collect { envelope ->
        if (envelope.payload.id == FIRST_EVENT_ID) {
          firstHandlerEntered.complete(Unit)
        }
        // Gate every delivery. If only the first handler were held, a later receipt could
        // complete its rendezvous hand-off and make capacity available before publish starts.
        handlerGate.await()
        check(receivedEventIds.add(envelope.payload.id)) {
          "Collector received duplicate event ID ${envelope.payload.id}"
        }
        receiptCount.incrementAndGet()
      }
    }

    runBlocking {
      withTimeout(SETUP_TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != 1) yield()
      }
      publishSetupEvent(FIRST_EVENT_ID)
      expectedEventIds.add(FIRST_EVENT_ID)
      withTimeout(SETUP_TIMEOUT_MILLIS) { firstHandlerEntered.await() }

      // Fill every immediately available slot without assuming how many events can be held
      // across SharedFlow and channelFlow's rendezvous hand-off. BUFFER_FULL is the observed
      // saturation boundary; the following suspending publisher must wait for downstream progress.
      var nextEventId = SECOND_EVENT_ID
      var admittedSetupEvents = 0
      while (true) {
        when (
          val admission = bus.tryPublish(
            topic,
            BackpressureEvent(nextEventId),
            EventMetadata(source = SOURCE, scopeId = scopeId),
          )
        ) {
          is DeliveryResult.Accepted -> {
            check(admission.subscriberCount == 1) {
              "Expected one collector while filling rendezvous capacity, received $admission"
            }
            expectedEventIds.add(nextEventId)
            admittedSetupEvents++
            check(admittedSetupEvents <= MAX_SETUP_EVENTS) {
              "Rendezvous setup exceeded its bounded in-flight event allowance"
            }
            nextEventId++
          }
          DeliveryResult.Rejected(RejectionReason.BUFFER_FULL) -> break
          else -> error(
            "Expected setup admission or BUFFER_FULL before starting the blocked publisher; " +
              "received $admission",
          )
        }
      }

      check(admittedSetupEvents > 0) {
        "Expected at least one queued receipt before measuring rendezvous backpressure"
      }
      check(bus.activePublisherCount(scopeId) == 0) {
        "Non-suspending setup admissions must release every publisher lease"
      }
      blockedEventId = nextEventId
      expectedEventIds.add(blockedEventId)
      blockedPublisherJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        blockedPublisherResult.complete(publish(blockedEventId))
      }

      verifyBackpressureActive()

      val contentionProbe = bus.tryPublish(
        topic,
        BackpressureEvent(PROBE_EVENT_ID),
        EventMetadata(source = SOURCE, scopeId = scopeId),
      )
      check(contentionProbe == DeliveryResult.Rejected(RejectionReason.PUBLISH_IN_PROGRESS)) {
        "Expected the suspended publisher to own the partition mutex; received $contentionProbe"
      }
      check(bus.activePublisherCount(scopeId) == 1) {
        "The non-suspending contention probe leaked or released the publisher lease"
      }
    }
  }

  /** Asserts that setup reached a real suspended publish, rather than merely filling the buffer. */
  public fun verifyBackpressureActive() {
    check(this::blockedPublisherJob.isInitialized) {
      "Backpressure publisher has not been started"
    }
    check(blockedPublisherJob.isActive && !blockedPublisherResult.isCompleted) {
      "Publisher must remain suspended until the downstream handler gate is released"
    }
    check(bus.activePublisherCount(scopeId) == 1) {
      "The suspended publisher must own exactly one scope lease"
    }
  }

  /** Releases the slow handler and verifies every admitted event is received exactly once. */
  public fun releaseBackpressure(): Int = runBlocking {
    handlerGate.complete(Unit)
    val result = withTimeout(OPERATION_TIMEOUT_MILLIS) { blockedPublisherResult.await() }
    check(result == DeliveryResult.Accepted(1)) {
      "Expected blocked publish to be accepted after the consumer resumed, received $result"
    }
    check(bus.activePublisherCount(scopeId) == 0) {
      "Successful backpressure release left an active publisher lease"
    }
    withTimeout(OPERATION_TIMEOUT_MILLIS) {
      while (!receivedEventIds.containsAll(expectedEventIds)) yield()
    }
    check(receivedEventIds == expectedEventIds) {
      "Receipt set differs from admitted IDs: expected=$expectedEventIds, received=$receivedEventIds"
    }
    check(receiptCount.get() == expectedEventIds.size) {
      "Expected exactly one receipt per admitted event: expected=${expectedEventIds.size}, actual=${receiptCount.get()}"
    }
    1
  }

  /** Closes a rendezvous-saturated bus and measures how quickly its publisher observes CLOSED. */
  public fun closeWhileBackpressured(): Int = runBlocking {
    verifyBackpressureActive()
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

  /** Cancels the caller-owned publisher and waits for its suspended emission to terminate. */
  public fun cancelPublisherWhileBackpressured(): Int = runBlocking {
    verifyBackpressureActive()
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
    if (!this::bus.isInitialized) return
    bus.close()
    runBlocking {
      withTimeout(OPERATION_TIMEOUT_MILLIS) {
        if (this@BackpressureLifecycleBenchmarkSupport::blockedPublisherJob.isInitialized) {
          blockedPublisherJob.cancelAndJoin()
        }
        if (this@BackpressureLifecycleBenchmarkSupport::collectorJob.isInitialized) {
          collectorJob.cancelAndJoin()
        }
        scope.coroutineContext[Job]?.cancelAndJoin()
        check(bus.activePublisherCount(scopeId) == 0) {
          "Fixture teardown left an active publisher lease"
        }
      }
    }
  }

  private suspend fun publishSetupEvent(id: Long) {
    val result = withTimeout(SETUP_TIMEOUT_MILLIS) { publish(id) }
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
    const val PROBE_EVENT_ID = Long.MIN_VALUE
    const val MAX_SETUP_EVENTS = 8
    const val SETUP_TIMEOUT_MILLIS = 20_000L
    const val OPERATION_TIMEOUT_MILLIS = 20_000L
  }
}
