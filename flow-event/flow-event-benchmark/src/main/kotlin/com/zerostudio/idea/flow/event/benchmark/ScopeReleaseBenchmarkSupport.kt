package com.zerostudio.idea.flow.event.benchmark

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield

/**
 * Isolates owner-local sequence reclamation cost from unrelated retained application scopes.
 *
 * Trial setup creates [backgroundScopeCount] unrelated scopes with retained sequence state.
 * Invocation setup creates one target scope with [targetSequenceKeyCount] retained topic keys.
 * The measured operation calls only releaseScope(targetScope); invocation teardown verifies that
 * the target's keys were removed and every background owner's keys remain intact.
 *
 * Sequence preparation uses a long-lived collector rather than Flow.first(). A first() collector
 * cancels its upstream immediately after receipt and can race the publisher's post-emission
 * sequence-index update. Keeping collection active through publisher completion makes the
 * retained-state fixture deterministic without changing the operation being benchmarked.
 */
public class ScopeReleaseBenchmarkSupport(
  private val backgroundScopeCount: Int,
  private val targetSequenceKeyCount: Int,
) {
  private val generation = AtomicLong()
  private lateinit var bus: InMemoryEventBus
  private lateinit var topics: List<EventTopic<SequenceEvent>>
  private var backgroundScopes: List<ScopeId> = emptyList()
  private var targetScopeValue: String? = null
  private var targetScopeReleased: Boolean = true
  private val targetScope: ScopeId
    get() = ScopeId(checkNotNull(targetScopeValue) { "Target scope has not been prepared" })

  public fun setUp() {
    require(backgroundScopeCount in MIN_BACKGROUND_SCOPES..MAX_BACKGROUND_SCOPES) {
      "backgroundScopeCount must be between $MIN_BACKGROUND_SCOPES and $MAX_BACKGROUND_SCOPES"
    }
    require(targetSequenceKeyCount in MIN_TARGET_KEYS..MAX_TARGET_KEYS) {
      "targetSequenceKeyCount must be between $MIN_TARGET_KEYS and $MAX_TARGET_KEYS"
    }

    bus = InMemoryEventBus()
    try {
      topics = List(MAX_TARGET_KEYS) { index ->
        EventTopic.of<SequenceEvent>("benchmark.scope-release.topic-$index")
      }
      backgroundScopes = List(backgroundScopeCount) { index ->
        ScopeId("jmh-scope-release-background-$index")
      }

      backgroundScopes.forEachIndexed { index, scopeId ->
        retainSequence(topics.first(), scopeId, index.toLong())
      }

      runBlocking { awaitQuiescence(backgroundScopes) }
      check(bus.activePartitionCount == 0) {
        "Background fixture retained ${bus.activePartitionCount} live partitions"
      }
      check(bus.activeUpstreamCount == 0) {
        "Background fixture retained ${bus.activeUpstreamCount} upstream collectors"
      }
      check(bus.retainedSequenceCount == backgroundScopeCount) {
        "Expected $backgroundScopeCount background sequence keys, found " + bus.retainedSequenceCount
      }
    } catch (failure: Throwable) {
      bus.close()
      throw failure
    }
  }

  /** Prepares target state outside the measured JMH invocation. */
  public fun prepareTargetScope() {
    check(targetScopeValue == null || targetScopeReleased) {
      "Previous target scope must be released before preparing another invocation"
    }
    targetScopeValue = "jmh-scope-release-target-" + generation.incrementAndGet()
    targetScopeReleased = false
    repeat(targetSequenceKeyCount) { index ->
      retainSequence(topics[index], targetScope, index.toLong())
    }
    verifyTargetScopePrepared()
  }

  /** Verifies the complete target fixture before the measured release operation begins. */
  public fun verifyTargetScopePrepared() {
    check(targetScopeValue != null && !targetScopeReleased) {
      "Target scope must be prepared and not yet released"
    }
    check(bus.activePartitionCount(targetScope) == 0) {
      "Target fixture must not retain a live partition"
    }
    check(bus.retainedSequenceCount(targetScope) == targetSequenceKeyCount) {
      "Target fixture expected $targetSequenceKeyCount sequence keys, found " +
        bus.retainedSequenceCount(targetScope)
    }
    backgroundScopes.forEach { scopeId ->
      check(bus.retainedSequenceCount(scopeId) == 1) {
        "Preparing $targetScope changed unrelated background scope $scopeId"
      }
    }
  }

  /** Measures only the target owner's indexed sequence-key reclamation. */
  public fun releaseTargetScope(): Int {
    check(!targetScopeReleased) { "Target scope has already been released" }
    check(bus.releaseScope(targetScope)) {
      "Target scope " + targetScope + " could not be released"
    }
    targetScopeReleased = true
    return 1
  }

  /** Verifies the operation did not mutate any unrelated owner state. */
  public fun verifyTargetScopeReleased() {
    check(targetScopeValue != null && targetScopeReleased) {
      "Target scope must be prepared and released before invocation verification"
    }
    check(bus.retainedSequenceCount(targetScope) == 0) {
      "Target scope " + targetScope + " retained sequence keys after the measured operation"
    }
    backgroundScopes.forEach { scopeId ->
      check(bus.retainedSequenceCount(scopeId) == 1) {
        "Releasing " + targetScope + " changed unrelated background scope " + scopeId
      }
    }
  }

  public fun tearDown() {
    if (!this::bus.isInitialized) return
    var failure: Throwable? = null
    try {
      runBlocking {
        awaitQuiescence(
          buildList {
            addAll(backgroundScopes)
            targetScopeValue?.let { add(ScopeId(it)) }
          },
        )
      }
      check(bus.activePartitionCount == 0) {
        "Scope-release benchmark teardown found ${bus.activePartitionCount} live partitions"
      }
      check(bus.activeUpstreamCount == 0) {
        "Scope-release benchmark teardown found ${bus.activeUpstreamCount} upstream collectors"
      }
      check(bus.retainedSequenceCount == backgroundScopeCount) {
        "Expected only background sequence keys before bus close; " +
          "found ${bus.retainedSequenceCount}"
      }
    } catch (caught: Throwable) {
      failure = caught
    }

    try {
      bus.close()
      runBlocking {
        withTimeout(TIMEOUT_MILLIS) {
          while (
            bus.activeUpstreamCount != 0 ||
            backgroundScopes.any { bus.activePublisherCount(it) != 0 } ||
            (targetScopeValue?.let { bus.activePublisherCount(ScopeId(it)) != 0 } ?: false)
          ) {
            yield()
          }
        }
      }
      check(bus.activePartitionCount == 0) {
        "Bus close left ${bus.activePartitionCount} live partitions"
      }
      check(bus.retainedSequenceCount == 0) {
        "Bus close left ${bus.retainedSequenceCount} retained sequence keys"
      }
    } catch (caught: Throwable) {
      if (failure == null) failure = caught else failure.addSuppressed(caught)
    }
    failure?.let { throw it }
  }

  private fun retainSequence(
    topic: EventTopic<SequenceEvent>,
    scopeId: ScopeId,
    value: Long,
  ) = runBlocking {
    val received = CompletableDeferred<SequenceEvent>()
    val releaseCollector = CompletableDeferred<Unit>()
    val receiver = launch {
      bus.events(topic, scopeId).collect { envelope ->
        received.complete(envelope.payload)
        releaseCollector.await()
      }
    }
    try {
      withTimeout(TIMEOUT_MILLIS) {
        while (bus.subscriberCount(topic, scopeId) != 1) yield()
      }
      val publisher = async {
        bus.publish(
          topic,
          SequenceEvent(value),
          EventMetadata(source = SOURCE, scopeId = scopeId),
        )
      }
      check(withTimeout(TIMEOUT_MILLIS) { received.await() }.value == value) {
        "Receiver observed an unexpected event for scope $scopeId"
      }
      releaseCollector.complete(Unit)
      val result = withTimeout(TIMEOUT_MILLIS) { publisher.await() }
      check(result == DeliveryResult.Accepted(1)) {
        "Expected one receiver for scope " + scopeId + ", received " + result
      }
    } finally {
      releaseCollector.complete(Unit)
      receiver.cancelAndJoin()
    }

    awaitQuiescence(listOf(scopeId))
    check(bus.retainedSequenceCount(scopeId) == 1) {
      "Expected exactly one retained sequence key for scope " + scopeId
    }
  }

  /**
   * Waits for every stage of a one-shot collection to release its owner before the fixture
   * reuses that owner or calls releaseScope. Partition eviction happens immediately before the
   * upstream collection counter is decremented, so checking only activePartitionCount is racy.
   */
  private suspend fun awaitQuiescence(scopes: List<ScopeId>) {
    withTimeout(TIMEOUT_MILLIS) {
      while (
        bus.activeUpstreamCount != 0 ||
        scopes.any { scopeId ->
          bus.activePartitionCount(scopeId) != 0 || bus.activePublisherCount(scopeId) != 0
        }
      ) {
        yield()
      }
    }
  }

  private data class SequenceEvent(val value: Long) : Event

  private companion object {
    const val SOURCE = "flow-event-jmh-scope-release"
    const val MIN_BACKGROUND_SCOPES = 1
    const val MAX_BACKGROUND_SCOPES = 128
    const val MIN_TARGET_KEYS = 1
    const val MAX_TARGET_KEYS = 16
    const val TIMEOUT_MILLIS = 10_000L
  }
}
