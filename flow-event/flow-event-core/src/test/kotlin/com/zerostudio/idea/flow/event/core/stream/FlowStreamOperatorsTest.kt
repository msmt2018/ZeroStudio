package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.util.MonotonicClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

class FlowStreamOperatorsTest {
  @Test
  fun chunkingFlushesOnSizeAndUpstreamCompletion() = runBlocking {
    val result = flowOf(1, 2, 3, 4, 5)
      .chunkedBySizeOrTime(maxSize = 2, windowNanos = 100)
      .toList()

    assertEquals(listOf(listOf(1, 2), listOf(3, 4), listOf(5)), result)
  }

  @Test
  fun chunkingFlushesWhenTheInjectedMonotonicWindowExpires() = runBlocking {
    val clock = ManualClock()
    val input = Channel<Int>(Channel.RENDEZVOUS)
    val output = Channel<List<Int>>(capacity = 1)
    val collector = launch {
      input.receiveAsFlow().chunkedBySizeOrTime(
        maxSize = 8,
        windowNanos = 10,
        clock = clock,
      ).collect { output.send(it) }
    }

    input.send(7)
    withTimeout(2_000) {
      while (clock.waiterCount() == 0) yield()
    }
    clock.advanceTo(10)
    assertEquals(listOf(7), withTimeout(2_000) { output.receive() })

    input.close()
    withTimeout(2_000) { collector.join() }
    output.close()
  }

  @Test
  fun throttleFirstUsesInjectedMonotonicTime() = runBlocking {
    var now = 0L
    val clock = MonotonicClock { now }
    val result = flow {
      emit(1)
      now = 5
      emit(2)
      now = 10
      emit(3)
    }.throttleFirst(windowNanos = 10, clock = clock).toList()

    assertEquals(listOf(1, 3), result)
  }

  @Test
  fun sampleFlushesTheFinalLatestValueWhenUpstreamCompletesBeforeFirstTick() = runBlocking {
    val result = flowOf(1, 2, 3)
      .sampleWithClock(periodNanos = 100, clock = ImmediateClock)
      .toList()

    assertEquals(listOf(3), result)
  }

  @Test
  fun debounceEmitsLatestValueAfterTheVirtualDeadline() = runBlocking {
    val clock = ManualClock()
    val result = async {
      flowOf("old", "latest").debounceWithClock(10, clock).toList()
    }
    withTimeout(2_000) {
      while (clock.waiterCount() == 0) yield()
    }
    clock.advanceTo(10)
    assertEquals(listOf("latest"), result.await())
  }

  private object ImmediateClock : MonotonicClock {
    override fun nowNanos(): Long = 0L
    override suspend fun awaitUntil(deadlineNanos: Long): Unit = awaitCancellation()
  }

  private class ManualClock : MonotonicClock {
    private var current = 0L
    private val waiters = mutableListOf<Pair<Long, CompletableDeferred<Unit>>>()

    @Synchronized
    override fun nowNanos(): Long = current

    override suspend fun awaitUntil(deadlineNanos: Long) {
      val waiter = synchronized(this) {
        if (current - deadlineNanos >= 0L) return
        CompletableDeferred<Unit>().also { waiters += deadlineNanos to it }
      }
      waiter.await()
    }

    @Synchronized
    fun waiterCount(): Int = waiters.count { !it.second.isCompleted }

    fun advanceTo(value: Long) {
      val ready = synchronized(this) {
        current = value
        waiters.filter { current - it.first >= 0L }.also { due ->
          waiters.removeAll(due.toSet())
        }
      }
      ready.forEach { it.second.complete(Unit) }
    }
  }
}
