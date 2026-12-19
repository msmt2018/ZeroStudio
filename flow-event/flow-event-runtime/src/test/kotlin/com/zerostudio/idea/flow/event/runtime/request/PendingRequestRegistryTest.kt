package com.zerostudio.idea.flow.event.runtime.request

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.nanoseconds

class PendingRequestRegistryTest {
  @Test
  fun responseCompletesOnceAndRemovesCorrelation() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val id = RequestId("request-1")
    val request = registry.open<String>(id, 1.hours) {}

    assertTrue(request.complete("response"))
    assertFalse(request.complete("late response"))
    assertEquals(RequestResult.Completed("response"), request.await())
    assertEquals(RequestState.COMPLETED, request.snapshot.value.state)
    assertNull(registry.find(id))
    assertEquals(0, registry.size)

    val reused = registry.open<String>(id, 1.hours) {}
    assertTrue(reused.cancel())
    assertEquals(RequestResult.Cancelled, reused.await())

    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun rejectsTimeoutsThatExceedTheSafeMonotonicComparisonRange() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)

    assertRejected {
      registry.open<String>(
        RequestId("request-oversized-timeout"),
        (Long.MAX_VALUE / 2L + 1L).nanoseconds,
      ) {}
    }
    assertEquals(0, registry.size)

    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun fakeMonotonicClockExpiresAndCancelsTransport() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    var nowNanos = 100L
    val registry = PendingRequestRegistry(owner, MonotonicClock { nowNanos })
    val cancelled = AtomicInteger()
    val request = registry.open<String>(
      id = RequestId("request-timeout"),
      timeout = 1.hours,
      cancelTransport = { cancelled.incrementAndGet() },
    )

    nowNanos += 1.hours.inWholeNanoseconds
    assertEquals(1, registry.expireDueRequests())
    assertEquals(RequestResult.TimedOut, request.await())
    assertEquals(RequestState.TIMED_OUT, request.snapshot.value.state)
    assertEquals(1, cancelled.get())
    assertEquals(0, registry.size)

    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun ownerDeadlineExpiresWithoutCallerPolling() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val cancelled = AtomicInteger()
    val request = registry.open<String>(
      RequestId("request-owned-deadline"),
      25.milliseconds,
    ) { cancelled.incrementAndGet() }

    assertEquals(RequestResult.TimedOut, request.await())
    assertEquals(RequestState.TIMED_OUT, request.snapshot.value.state)
    assertEquals(1, cancelled.get())
    assertEquals(0, registry.size)
    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun callerCancellationPropagatesToTransportExactlyOnce() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val cancelled = AtomicInteger()
    val request = registry.open<String>(
      RequestId("request-cancel"),
      1.hours,
    ) { cancelled.incrementAndGet() }
    val waiter = async(start = CoroutineStart.UNDISPATCHED) { request.await() }

    waiter.cancelAndJoin()

    assertEquals(RequestState.CANCELLED, request.snapshot.value.state)
    assertEquals(1, cancelled.get())
    assertEquals(0, registry.size)
    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun rejectsTimeoutAboveHalfLongNanosecondRange() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val overLimit = ((Long.MAX_VALUE / 2L) / 1_000_000L + 1L).milliseconds

    assertRejected {
      registry.open<String>(RequestId("request-timeout-overflow"), overLimit) {}
    }

    assertEquals(0, registry.size)
    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun duplicateIdsAreRejectedAndExplicitCancellationIsIdempotent() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val id = RequestId("request-duplicate")
    val cancelled = AtomicInteger()
    val request = registry.open<String>(id, 1.hours) { cancelled.incrementAndGet() }

    assertRejected { registry.open<String>(id, 1.hours) {} }
    assertTrue(request.cancel())
    assertFalse(request.cancel())
    assertEquals(RequestResult.Cancelled, request.await())
    assertEquals(1, cancelled.get())
    assertEquals(0, registry.size)

    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun closeCancelsEveryRequestAndReportsTransportCleanupFailure() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val cleanupFailure = IllegalStateException("transport cleanup failed")
    val secondCancelled = AtomicInteger()
    val first = registry.open<String>(RequestId("request-close-1"), 1.hours) {
      throw cleanupFailure
    }
    val second = registry.open<String>(RequestId("request-close-2"), 1.hours) {
      secondCancelled.incrementAndGet()
    }

    var observedFailure: Throwable? = null
    try {
      registry.close()
    } catch (failure: Throwable) {
      observedFailure = failure
    }

    assertSame(cleanupFailure, observedFailure)
    assertEquals(RequestRegistryState.CLOSED, registry.state)
    assertEquals(RequestState.FAILED, first.snapshot.value.state)
    assertEquals(RequestResult.Failed(FailureCode.INTERNAL), first.await())
    assertEquals(RequestResult.Cancelled, second.await())
    assertEquals(1, secondCancelled.get())
    assertEquals(0, registry.size)
    ownerJob.cancel()
  }

  @Test
  fun transportCleanupFailureCompletesRequestAsInternalFailure() = runBlocking {
    val ownerJob = SupervisorJob()
    val owner = CoroutineScope(ownerJob + Dispatchers.Default)
    val registry = PendingRequestRegistry(owner)
    val cleanupFailure = IllegalArgumentException("cannot cancel transport")
    val request = registry.open<String>(RequestId("request-cleanup-error"), 1.hours) {
      throw cleanupFailure
    }

    var observedFailure: Throwable? = null
    try {
      request.cancel()
    } catch (failure: Throwable) {
      observedFailure = failure
    }

    assertSame(cleanupFailure, observedFailure)
    assertEquals(RequestState.FAILED, request.snapshot.value.state)
    assertEquals(RequestResult.Failed(FailureCode.INTERNAL), request.await())
    registry.close()
    ownerJob.cancel()
  }

  @Test
  fun domainCloseCancelsPendingRequestsAndRejectsNewOnes() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val cancelled = AtomicInteger()
    val request = domain.openRequest<String>(
      RequestId("domain-request"),
      1.hours,
    ) { cancelled.incrementAndGet() }

    domain.close()

    assertEquals(RequestResult.Cancelled, request.await())
    assertEquals(1, cancelled.get())
    assertEquals(0, domain.activeRequestCount)
    assertRejected {
      domain.openRequest<String>(RequestId("closed-domain-request"), 1.hours) {}
    }

    hub.close()
    parentJob.cancel()
  }

  private fun createHub(parentJob: Job): FlowEventHub {
    val bus = InMemoryEventBus()
    return FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
  }

  private suspend fun assertRejected(block: suspend () -> Any?) {
    var rejected = false
    try {
      block()
    } catch (_: IllegalArgumentException) {
      rejected = true
    } catch (_: IllegalStateException) {
      rejected = true
    }
    assertTrue(rejected)
  }
}
