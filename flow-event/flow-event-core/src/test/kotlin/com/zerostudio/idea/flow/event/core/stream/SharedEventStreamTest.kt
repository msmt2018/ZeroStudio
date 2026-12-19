package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.StreamEmissionResult

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedEventStreamTest {
  @Test
  fun asFlowHidesTheSharedFlowRuntimeType() {
    val stream = SharedEventStream<Int>()
    val plainFlow = stream.asFlow()

    assertTrue(plainFlow !is kotlinx.coroutines.flow.SharedFlow<*>)
  }


  @Test
  fun broadcastsToEveryActiveCollector() = runBlocking {
    val stream = SharedEventStream<Int>()
    val first = async { stream.flow.first() }
    val second = async { stream.flow.first() }
    awaitSubscribers(stream, expected = 2)

    assertEquals(StreamEmissionResult.Accepted(2), stream.emit(42))
    assertEquals(42, first.await())
    assertEquals(42, second.await())
    assertEquals(0, stream.subscriberCount)
  }

  @Test
  fun doesNotClaimAdmissionWhenThereAreNoCollectorsAndNoReplay() = runBlocking {
    val stream = SharedEventStream<Int>()

    assertEquals(StreamEmissionResult.NoSubscribers, stream.emit(1))
    assertEquals(StreamEmissionResult.NoSubscribers, stream.tryEmit(2))
    assertTrue(stream.replayCache.isEmpty())
  }

  @Test
  fun replayRetainsValuesForCollectorsThatSubscribeLater() = runBlocking {
    val stream = SharedEventStream<Int>(EventStreamConfig(replay = 1, extraBufferCapacity = 0))

    assertEquals(StreamEmissionResult.Accepted(0), stream.emit(7))
    assertEquals(7, withTimeout(2_000) { stream.flow.first() })
  }

  @Test
  fun tryEmitReportsFullSharedBufferWithoutDroppingTheValue() = runBlocking {
    val stream = SharedEventStream<Int>(EventStreamConfig(extraBufferCapacity = 1))
    val firstReceived = CompletableDeferred<Unit>()
    val releaseCollector = CompletableDeferred<Unit>()
    val collector = launch {
      stream.flow.collect { value ->
        if (value == 1) {
          firstReceived.complete(Unit)
          releaseCollector.await()
        }
      }
    }
    awaitSubscribers(stream)

    assertEquals(StreamEmissionResult.Accepted(1), stream.emit(1))
    firstReceived.await()
    assertEquals(StreamEmissionResult.Accepted(1), stream.emit(2))
    assertEquals(StreamEmissionResult.BufferFull, stream.tryEmit(3))

    releaseCollector.complete(Unit)
    collector.cancelAndJoin()
  }

  private suspend fun awaitSubscribers(
    stream: SharedEventStream<*>,
    expected: Int = 1,
  ) {
    withTimeout(2_000) {
      while (stream.subscriberCount < expected) yield()
    }
  }
}
