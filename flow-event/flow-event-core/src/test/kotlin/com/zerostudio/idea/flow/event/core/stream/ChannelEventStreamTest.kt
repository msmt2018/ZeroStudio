package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChannelEventStreamTest {
  @Test
  fun distributesQueueElementsAcrossCompetingCollectors() = runBlocking {
    val stream = ChannelEventStream<Int>(capacity = 2)
    val first = async { stream.flow.first() }
    val second = async { stream.flow.first() }

    stream.send(10)
    stream.send(20)

    val values = setOf(withTimeout(2_000) { first.await() }, withTimeout(2_000) { second.await() })
    assertEquals(setOf(10, 20), values)
    stream.close()
  }

  @Test
  fun trySendReportsFullAndClosedQueues() {
    val stream = ChannelEventStream<Int>(capacity = 1)
    assertTrue(stream.trySend(1).isSuccess)
    assertFalse(stream.trySend(2).isSuccess)
    stream.close()
    assertFalse(stream.trySend(3).isSuccess)
  }
}
