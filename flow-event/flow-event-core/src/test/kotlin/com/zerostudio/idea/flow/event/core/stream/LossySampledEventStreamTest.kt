package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.StreamEmissionResult

import com.zerostudio.idea.flow.event.core.delivery.OverflowPolicy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LossySampledEventStreamTest {
  @Test
  fun dropOldestAccountsForTheEvictedElement() = runBlocking {
    val dropped = mutableListOf<Int>()
    val stream = LossySampledEventStream<Int>(
      capacity = 1,
      overflow = OverflowPolicy.DROP_OLDEST,
      onDropped = { dropped += it },
    )

    assertEquals(StreamEmissionResult.Accepted(0), stream.tryEmit(1))
    assertEquals(StreamEmissionResult.Dropped(1), stream.tryEmit(2))
    assertEquals(1L, stream.droppedCount)
    assertEquals(listOf(1), dropped)
    assertEquals(2, stream.flow.first())
  }

  @Test
  fun dropLatestAccountsForTheNewElementWhileRetainingTheOldOne() = runBlocking {
    val stream = LossySampledEventStream<Int>(
      capacity = 1,
      overflow = OverflowPolicy.DROP_LATEST,
      onDropped = {},
    )

    stream.tryEmit(10)
    assertEquals(StreamEmissionResult.Dropped(1), stream.tryEmit(20))
    assertEquals(1L, stream.droppedCount)
    assertEquals(10, stream.flow.first())
  }

  @Test
  fun cancellingTheQueueAccountsForEveryBufferedUndeliveredElement() {
    val dropped = mutableListOf<Int>()
    val stream = LossySampledEventStream<Int>(
      capacity = 2,
      overflow = OverflowPolicy.DROP_OLDEST,
      onDropped = { dropped += it },
    )

    assertEquals(StreamEmissionResult.Accepted(0), stream.tryEmit(1))
    assertEquals(StreamEmissionResult.Accepted(0), stream.tryEmit(2))
    stream.cancel()

    assertEquals(2L, stream.droppedCount)
    assertEquals(setOf(1, 2), dropped.toSet())
    assertEquals(StreamEmissionResult.Closed, stream.tryEmit(3))
  }

  @Test(expected = IllegalArgumentException::class)
  fun unboundedOrZeroCapacityCannotBeConfigured() {
    LossySampledEventStream<Int>(0, OverflowPolicy.DROP_OLDEST, onDropped = {})
  }
}
