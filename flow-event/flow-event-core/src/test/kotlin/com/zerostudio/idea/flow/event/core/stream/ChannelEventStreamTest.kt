package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ClosedSendChannelException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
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
    Unit
  }

  @Test
  fun rejectsUnlimitedCapacityToPreserveBoundedQueueSemantics() {
    try {
      ChannelEventStream<Int>(capacity = Channel.UNLIMITED)
      throw AssertionError("Expected unbounded capacity to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertEquals("unbounded Channel capacity is not supported", expected.message)
    }
  }

  @Test
  fun cancellationReportsBufferedUndeliveredElements() {
    val undelivered = mutableListOf<Int>()
    val stream = ChannelEventStream<Int>(capacity = 1, onUndeliveredElement = { undelivered.add(it) })
    assertTrue(stream.trySend(5).isSuccess)

    stream.cancel()

    assertEquals(listOf(5), undelivered)
  }

  @Test
  fun closeDrainsBufferedAndAlreadySuspendedSendsAndRejectsNewSenders() = runBlocking {
    val stream = ChannelEventStream<Int>(capacity = 1)
    stream.send(1)

    val senderCompleted = CompletableDeferred<Unit>()
    val sender = launch(start = CoroutineStart.UNDISPATCHED) {
      stream.send(2)
      senderCompleted.complete(Unit)
    }
    assertTrue(sender.isActive)

    assertTrue(stream.close())
    assertFalse(stream.trySend(3).isSuccess)
    assertEquals(listOf(1, 2), stream.flow.toList())
    sender.join()
    withTimeout(2_000) { senderCompleted.await() }

    val rejectedSenderFailure = CompletableDeferred<Throwable>()
    val rejectedSender = launch(start = CoroutineStart.UNDISPATCHED) {
      try {
        stream.send(4)
        rejectedSenderFailure.complete(AssertionError("A new sender completed after close"))
      } catch (failure: ClosedSendChannelException) {
        rejectedSenderFailure.complete(failure)
      }
    }
    rejectedSender.join()

    assertTrue(withTimeout(2_000) { rejectedSenderFailure.await() } is ClosedSendChannelException)
    assertFalse(stream.close())
  }

  @Test
  fun cancelReleasesSuspendedSendersAndDiscardsBufferedElements() = runBlocking {
    val undelivered = mutableListOf<Int>()
    val stream = ChannelEventStream<Int>(capacity = 1, onUndeliveredElement = { undelivered.add(it) })
    stream.send(1)

    val senderFailure = CompletableDeferred<Throwable>()
    val sender = launch(start = CoroutineStart.UNDISPATCHED) {
      try {
        stream.send(2)
        senderFailure.complete(AssertionError("A sender completed after the queue was full"))
      } catch (failure: CancellationException) {
        senderFailure.complete(failure)
      }
    }
    assertTrue(sender.isActive)

    stream.cancel()
    sender.join()

    assertTrue(withTimeout(2_000) { senderFailure.await() } is CancellationException)
    assertEquals(2, undelivered.size)
    assertEquals(setOf(1, 2), undelivered.toSet())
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
