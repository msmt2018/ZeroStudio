package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ManagedFlowSubscriptionTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun composedColdFlowUsesOneLazyManagedCollectionAndPreservesOrder() = runBlocking {
    val collectionCount = AtomicInteger()
    val scopeId = ScopeId("managed-flow:composition")
    val owner = CoroutineScope(SupervisorJob(coroutineContext[Job]) + Dispatchers.Default)
    val received = ArrayList<Int>()
    val composed = flow {
      collectionCount.incrementAndGet()
      emit(envelope(scopeId, 1))
      emit(envelope(scopeId, 2))
      emit(envelope(scopeId, 3))
    }
    val handle = composed.subscribeIn(
      ownerScope = owner,
      options = SubscriptionOptions(
        start = kotlinx.coroutines.CoroutineStart.LAZY,
        filter = { it.payload.value >= 2 },
      ),
    ) { received += it.payload.value }

    assertEquals(0, collectionCount.get())
    assertEquals(emptyList<Int>(), received)
    assertTrue(handle.start())
    assertFalse(handle.start())

    withTimeout(2_000) { handle.join() }

    assertEquals(1, collectionCount.get())
    assertEquals(listOf(2, 3), received)
    assertTrue(handle.isCompleted)
    owner.cancel()
  }

  @Test
  fun sharedFlowReadinessBarrierRunsAfterCollectorRegistration() = runBlocking {
    val scopeId = ScopeId("managed-flow:readiness")
    val owner = CoroutineScope(SupervisorJob(coroutineContext[Job]) + Dispatchers.Default)
    val source = MutableSharedFlow<EventEnvelope<Signal>>(extraBufferCapacity = 1)
    val ready = CompletableDeferred<Unit>()
    val received = CompletableDeferred<Int>()
    val handle = source.asSharedFlow().subscribeIn(
      ownerScope = owner,
      options = SubscriptionOptions(),
      onSubscriptionReady = { ready.complete(Unit) },
    ) { received.complete(it.payload.value) }

    withTimeout(2_000) { ready.await() }
    source.emit(envelope(scopeId, 91))
    assertEquals(91, withTimeout(2_000) { received.await() })

    handle.cancelAndJoin()
    owner.cancel()
  }

  @Test
  fun ownerCancellationPropagatesToComposedFlowAndCompletesItsHandle() = runBlocking {
    val ownerJob = SupervisorJob(coroutineContext[Job])
    val owner = CoroutineScope(coroutineContext + ownerJob)
    val started = CompletableDeferred<Unit>()
    val completed = CompletableDeferred<Throwable?>()
    val source = flow<EventEnvelope<Signal>> {
      started.complete(Unit)
      awaitCancellation()
    }.onCompletion { completed.complete(it) }
    val handle = source.subscribeIn(owner) { }

    withTimeout(2_000) { started.await() }
    ownerJob.cancel()
    withTimeout(2_000) { handle.join() }

    assertTrue(handle.isCompleted)
    assertTrue(withTimeout(2_000) { completed.await() } is CancellationException)
  }

  private fun envelope(
    scopeId: ScopeId,
    value: Int,
  ): EventEnvelope<Signal> = EventEnvelope(
    topicId = "managed-flow.signal",
    metadata = EventMetadata(source = "managed-flow-test", scopeId = scopeId),
    payload = Signal(value),
  )
}
