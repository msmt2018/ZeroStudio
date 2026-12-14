package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CallbackFlowAdapterTest {
  @Test
  fun defaultCapacityCollectsAndReleasesRegistration() = runTest {
    val unregisterCount = AtomicInteger()
    val value = CallbackFlowAdapter<Int>().asFlow { listener ->
      listener(5)
      ListenerRegistration { unregisterCount.incrementAndGet() }
    }.first()

    assertEquals(5, value)
    assertEquals(1, unregisterCount.get())
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun collectionUnregistersListenerOnceOnCancellation() = runTest {
    val unregisterCount = AtomicInteger()
    lateinit var emit: (Int) -> Unit
    val values = mutableListOf<Int>()
    val collection: Job = launch(start = CoroutineStart.UNDISPATCHED) {
      CallbackFlowAdapter<Int>(capacity = 2).asFlow { listener ->
        emit = listener
        ListenerRegistration { unregisterCount.incrementAndGet() }
      }.collect { values += it }
    }

    try {
      runCurrent()
      emit(7)
      runCurrent()
      assertEquals(listOf(7), values)

      collection.cancel()
      runCurrent()
      collection.join()

      assertEquals(1, unregisterCount.get())
    } finally {
      collection.cancelAndJoin()
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun overflowingBoundedBufferFailsCollectionAndUnregisters() = runTest {
    val unregisterCount = AtomicInteger()
    val firstReceived = CompletableDeferred<Unit>()
    val releaseCollector = CompletableDeferred<Unit>()
    lateinit var emit: (Int) -> Unit
    var observedFailure: Throwable? = null
    val collection = launch(start = CoroutineStart.UNDISPATCHED) {
      try {
        CallbackFlowAdapter<Int>(capacity = 1).asFlow { listener ->
          emit = listener
          ListenerRegistration { unregisterCount.incrementAndGet() }
        }.collect { value ->
          if (value == 1) {
            firstReceived.complete(Unit)
            releaseCollector.await()
          }
        }
      } catch (failure: Throwable) {
        observedFailure = failure
      }
    }

    try {
      runCurrent()
      emit(1)
      runCurrent()
      assertTrue(firstReceived.isCompleted)
      repeat(128) { emit(it + 2) }
      releaseCollector.complete(Unit)
      runCurrent()
      collection.join()
    } finally {
      releaseCollector.complete(Unit)
      collection.cancelAndJoin()
    }

    val overflow = observedFailure
    check(overflow is CallbackBufferOverflowException)
    assertEquals(1, overflow.capacity)
    assertEquals(1, unregisterCount.get())
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun registrationFailurePropagatesWithoutInventingCleanup() = runTest {
    val registrationFailure = IllegalStateException("registration failed")
    var observedFailure: Throwable? = null

    try {
      CallbackFlowAdapter<Int>(capacity = 1)
        .asFlow<Int> { throw registrationFailure }
        .toList(mutableListOf())
    } catch (failure: Throwable) {
      observedFailure = failure
    }

    assertSame(registrationFailure, observedFailure)
  }
}
