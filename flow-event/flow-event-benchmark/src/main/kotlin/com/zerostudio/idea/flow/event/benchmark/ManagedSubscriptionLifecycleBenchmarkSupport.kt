package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/**
 * Measures managed Flow subscription registration and cancellation under a stable fan-out load.
 *
 * Each JMH worker owns an isolated bus and structured coroutine owner. Stable collectors remain
 * active for the trial; every measured operation adds one managed subscription, waits until its
 * upstream collector is registered, cancels and joins it, and waits until the routing partition
 * returns to its baseline subscriber count. No sleeps or assumed dispatcher timing are used.
 *
 * The benchmark measures lifecycle overhead, not event-handler throughput or durable delivery.
 */
public class ManagedSubscriptionLifecycleBenchmarkSupport(
  private val stableCollectorCount: Int,
) : AutoCloseable {
  private val bus = InMemoryEventBus()
  private val topic = EventTopic.of<Signal>("benchmark.managed-subscription.lifecycle")
  private val scope = EventScope.of(
    "benchmark-managed-subscription-workspace",
    EventScopeType.WORKSPACE,
  )
  private val ownerJob = SupervisorJob()
  private val ownerScope = CoroutineScope(Dispatchers.Default + ownerJob)
  private val stableHandles = ArrayList<SubscriptionHandle>(stableCollectorCount)

  private var started = false
  private var closed = false

  init {
    require(stableCollectorCount > 0) { "stableCollectorCount must be positive" }
  }

  /** Creates the stable collector population before JMH measurement begins. */
  public fun start() {
    check(!started) { "Benchmark support has already been started" }
    check(!closed) { "Benchmark support is closed" }

    try {
      runBlocking {
        repeat(stableCollectorCount) {
          stableHandles += bus.subscribeIn(topic, scope, ownerScope) { }
        }
        awaitSubscriberCount(stableCollectorCount)
      }
      started = true
    } catch (failure: Throwable) {
      close()
      throw failure
    }
  }

  /**
   * Measures one complete managed subscription lifecycle against the stable collector baseline.
   *
   * The handle is always cancelled and joined, including when the registration barrier fails.
   * The postcondition is checked before the operation returns so repeated JMH invocations cannot
   * silently accumulate subscriptions or hide a lifecycle leak.
   */
  public fun subscribeAndCancel() {
    check(started && !closed) { "Benchmark support must be started and open" }

    runBlocking {
      val handle = bus.subscribeIn(topic, scope, ownerScope) { }
      try {
        awaitSubscriberCount(stableCollectorCount + 1)
      } finally {
        handle.cancelAndJoin()
      }
      awaitSubscriberCount(stableCollectorCount)
      check(bus.activeUpstreamCount == stableCollectorCount) {
        "Managed subscription cleanup did not restore the upstream collector baseline"
      }
    }
  }

  override fun close() {
    if (closed) return
    closed = true

    runBlocking {
      stableHandles.forEach { it.cancelAndJoin() }
      stableHandles.clear()
      ownerJob.cancelAndJoin()
      bus.close()

      withTimeout(CLEANUP_TIMEOUT_MILLIS) {
        while (bus.activeUpstreamCount != 0) yield()
      }

      check(bus.activePartitionCount == 0) {
        "Benchmark teardown left active event partitions"
      }
    }
  }

  private suspend fun awaitSubscriberCount(expected: Int) {
    withTimeout(SETUP_TIMEOUT_MILLIS) {
      while (
        bus.subscriberCount(topic, scope) != expected ||
          bus.activeUpstreamCount != expected
      ) {
        yield()
      }
    }
  }

  private object Signal : Event

  private companion object {
    const val SETUP_TIMEOUT_MILLIS = 5_000L
    const val CLEANUP_TIMEOUT_MILLIS = 5_000L
  }
}
