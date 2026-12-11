package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventStreamFactoryTest {
  @Test
  fun stateStreamProvidesAtomicUpdatesAndReadOnlyState() {
    val state = EventStreamFactory.state(1)

    assertEquals(1, state.value)
    assertEquals(1, state.getAndUpdate { it + 1 })
    assertEquals(2, state.updateAndGet { it + 1 })
    assertFalse(state.compareAndSet(expect = 1, update = 10))
    assertTrue(state.compareAndSet(expect = 3, update = 4))
    state.set(5)

    assertEquals(5, state.value)
    assertEquals(5, state.flow.value)
  }

  @Test
  fun stateStreamConcurrentUpdatesAreNotLost() = runBlocking {
    val state = EventStreamFactory.state(0)
    val workers = List(8) {
      launch {
        repeat(1_000) {
          state.update { current -> current + 1 }
        }
      }
    }

    workers.forEach { it.join() }
    assertEquals(8_000, state.value)
  }

  @Test
  fun channelStreamPreservesFifoAndDrainsAfterClose() = runBlocking {
    val queue = EventStreamFactory.channel<Int>(BufferPolicy(capacity = 4))
    val received = ArrayList<Int>()
    val collector = launch { queue.flow.toList(received) }

    queue.send(1)
    queue.send(2)
    queue.send(3)
    assertTrue(queue.close())
    assertFalse(queue.close())
    collector.join()

    assertEquals(listOf(1, 2, 3), received)
  }

  @Test
  fun channelTrySendReportsFullQueueWithoutDroppingAcceptedWork() = runBlocking {
    val queue = EventStreamFactory.channel<Int>(BufferPolicy(capacity = 1))

    assertTrue(queue.trySend(1).isSuccess)
    assertTrue(queue.trySend(2).isFailure)
    assertEquals(1, queue.flow.first())
    assertTrue(queue.trySend(3).isSuccess)
    assertTrue(queue.close())
    assertEquals(3, queue.flow.first())
  }

  @Test
  fun suspendingSendResumesWhenAReceiverFreesCapacity() = runBlocking {
    val queue = EventStreamFactory.channel<Int>(BufferPolicy(capacity = 1))
    val secondSendCompleted = CompletableDeferred<Unit>()

    queue.send(1)
    val sender = launch {
      queue.send(2)
      secondSendCompleted.complete(Unit)
    }
    yield()
    assertFalse(secondSendCompleted.isCompleted)

    assertEquals(1, queue.flow.first())
    secondSendCompleted.await()
    assertEquals(2, queue.flow.first())

    queue.close()
    sender.join()
  }

  @Test
  fun multipleCollectorsCompeteForEachQueueElementExactlyOnce() = runBlocking {
    val queue = EventStreamFactory.channel<Int>(BufferPolicy(capacity = 4))
    val first = async { queue.flow.first() }
    val second = async { queue.flow.first() }

    queue.send(10)
    queue.send(20)

    val received = setOf(first.await(), second.await())
    assertEquals(setOf(10, 20), received)
    assertTrue(queue.close())
  }

  @Test
  fun factoryCreatesIndependentStreamInstances() {
    val first = EventStreamFactory.state("first")
    val second = EventStreamFactory.state("second")

    first.set("updated")

    assertEquals("updated", first.value)
    assertEquals("second", second.value)
    assertEquals(64, EventStreamFactory.channel<Int>().bufferPolicy.capacity)
    assertEquals(0, EventStreamFactory.shared<Int>().subscriberCount)
  }
}
