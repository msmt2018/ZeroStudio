package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test

class SharedEventStreamTest {
  @Test
  fun broadcastsToAllCollectorsAndReportsSubscriberCount() = runBlocking {
    val stream = SharedEventStream<Int>(EventStreamConfig(extraBufferCapacity = 1))
    val first = async { stream.flow.first() }
    val second = async { stream.flow.first() }

    withTimeout(2_000) {
      while (stream.subscriberCount != 2) yield()
    }

    assertEquals(StreamEmissionResult.Accepted(2), stream.emit(42))
    assertEquals(42, first.await())
    assertEquals(42, second.await())
  }

  @Test
  fun doesNotClaimAdmissionWhenThereAreNoCollectorsAndNoReplay() {
    val stream = SharedEventStream<Int>()
    assertEquals(StreamEmissionResult.NoSubscribers, stream.tryEmit(1))
  }

  @Test
  fun tryEmitReportsFullForRendezvousWithAnActiveCollector() = runBlocking {
    val stream = SharedEventStream<Int>(EventStreamConfig(extraBufferCapacity = 0))
    val collector = async { stream.flow.first() }
    withTimeout(2_000) {
      while (stream.subscriberCount != 1) yield()
    }

    assertEquals(StreamEmissionResult.BufferFull, stream.tryEmit(9))
    assertEquals(StreamEmissionResult.Accepted(1), stream.emit(10))
    assertEquals(10, collector.await())
  }

  @Test
  fun rejectsBufferCapacityArithmeticOverflow() {
    try {
      EventStreamConfig(replay = Int.MAX_VALUE, extraBufferCapacity = 1)
      throw AssertionError("Expected replay and extra capacity overflow to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertEquals(
        "replay + extraBufferCapacity must not overflow the SharedFlow buffer size",
        expected.message,
      )
    }
  }

  @Test
  fun replayRetainsValuesWithoutActiveCollectors() {
    val stream = SharedEventStream<Int>(EventStreamConfig(replay = 1, extraBufferCapacity = 0))
    assertEquals(StreamEmissionResult.Accepted(0), stream.tryEmit(7))
    assertEquals(7, runBlocking { stream.flow.first() })
  }
}
