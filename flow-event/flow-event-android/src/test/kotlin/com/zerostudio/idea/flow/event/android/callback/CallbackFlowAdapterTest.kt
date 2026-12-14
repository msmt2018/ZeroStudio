package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class CallbackFlowAdapterTest {
  @Test
  fun defaultCapacityCollectsAndReleasesRegistration() = runBlocking {
    val unregisterCount = AtomicInteger()
    val value = CallbackFlowAdapter<Int>().asFlow { listener ->
      listener(5)
      ListenerRegistration { unregisterCount.incrementAndGet() }
    }.first()

    assertEquals(5, value)
    assertEquals(1, unregisterCount.get())
  }

  @Test
  fun collectionUnregistersListenerOnceOnCancellation() = runBlocking {
    val unregisterCount = AtomicInteger()
    lateinit var emit: (Int) -> Unit
    val values = mutableListOf<Int>()
    val collection: Job = launch(start = CoroutineStart.UNDISPATCHED) {
      CallbackFlowAdapter<Int>(bufferCapacity = 2).asFlow { listener ->
        emit = listener
        ListenerRegistration { unregisterCount.incrementAndGet() }
      }.collect { values += it }
    }

    try {
      yield()
      emit(7)
      yield()
      assertEquals(listOf(7), values)

      collection.cancelAndJoin()

      assertEquals(1, unregisterCount.get())
    } finally {
      collection.cancelAndJoin()
    }
  }

  @Test
  fun overflowingBoundedBufferFailsCollectionAndUnregisters() = runBlocking {
    val unregisterCount = AtomicInteger()
    val firstReceived = CompletableDeferred<Unit>()
    val releaseCollector = CompletableDeferred<Unit>()
    lateinit var emit: (Int) -> Unit
    var observedFailure: Throwable? = null
    val collection = launch(start = CoroutineStart.UNDISPATCHED) {
      try {
        CallbackFlowAdapter<Int>(bufferCapacity = 1).asFlow { listener ->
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
      yield()
      emit(1)
      yield()
      assertTrue(firstReceived.isCompleted)
      repeat(128) { emit(it + 2) }
      releaseCollector.complete(Unit)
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

  @Test
  fun registrationFailurePropagatesWithoutInventingCleanup() = runBlocking {
    val registrationFailure = IllegalStateException("registration failed")
    var observedFailure: Throwable? = null

    try {
      CallbackFlowAdapter<Int>(bufferCapacity = 1)
        .asFlow { throw registrationFailure }
        .toList(mutableListOf())
    } catch (failure: Throwable) {
      observedFailure = failure
    }

    assertSame(registrationFailure, observedFailure)
  }
}
