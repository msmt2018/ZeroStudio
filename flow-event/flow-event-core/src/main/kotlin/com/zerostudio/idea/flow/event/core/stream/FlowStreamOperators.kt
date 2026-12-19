package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.util.MonotonicClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.util.concurrent.atomic.AtomicReference

/**
 * Cold, context-preserving operators for bounded event processing.
 *
 * No operator changes the upstream context with withContext. Timer-backed operators use an
 * injectable MonotonicClock so tests can advance virtual time deterministically.
 */

/** Emits bounded batches when [maxSize] is reached, [windowNanos] elapses, or upstream completes. */
public fun <T> Flow<T>.chunkedBySizeOrTime(
  maxSize: Int,
  windowNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<List<T>> {
  require(maxSize in 1..MAX_BATCH_SIZE) { "maxSize must be within 1..$MAX_BATCH_SIZE" }
  require(windowNanos in 1L..MonotonicClock.MAX_SAFE_INTERVAL_NANOS) {
    "windowNanos must be within the safe positive monotonic interval"
  }

  return channelFlow {
    val input = Channel<T>(Channel.RENDEZVOUS)
    val timerSignals = Channel<Long>(Channel.CONFLATED)
    val producer = launch {
      try {
        this@chunkedBySizeOrTime.collect { input.send(it) }
      } finally {
        input.close()
      }
    }

    val batch = ArrayList<T>(maxSize)
    var generation = 0L
    var timer: Job? = null
    var upstreamCompleted = false

    try {
      while (!upstreamCompleted || batch.isNotEmpty()) {
        select<Unit> {
          input.onReceiveCatching { result ->
            if (result.isClosed) {
              upstreamCompleted = true
              timer?.cancel()
              timer = null
              if (batch.isNotEmpty()) {
                send(batch.toList())
                batch.clear()
              }
            } else {
              val value = result.getOrThrow()
              if (batch.isEmpty()) {
                generation++
                val token = generation
                val deadline = clock.nowNanos() + windowNanos
                timer = launch {
                  clock.awaitUntil(deadline)
                  timerSignals.send(token)
                }
              }
              batch.add(value)
              if (batch.size >= maxSize) {
                timer?.cancel()
                timer = null
                generation++
                send(batch.toList())
                batch.clear()
              }
            }
          }
          timerSignals.onReceive { token ->
            if (token == generation && batch.isNotEmpty()) {
              timer = null
              generation++
              send(batch.toList())
              batch.clear()
            }
          }
        }
      }
    } finally {
      timer?.cancel()
      producer.cancel()
      producer.join()
      input.cancel()
      timerSignals.cancel()
    }
  }
}.buffer(Channel.RENDEZVOUS)

/** Emits at most the first upstream value in each [windowNanos] interval. */
public fun <T> Flow<T>.throttleFirst(
  windowNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<T> {
  require(windowNanos in 1L..MonotonicClock.MAX_SAFE_INTERVAL_NANOS) {
    "windowNanos must be within the safe positive monotonic interval"
  }
  return kotlinx.coroutines.flow.flow {
    var lastEmission: Long? = null
    this@throttleFirst.collect { value ->
      val now = clock.nowNanos()
      val previous = lastEmission
      if (previous == null || now - previous >= windowNanos) {
        lastEmission = now
        emit(value)
      }
    }
  }
}

/**
 * Emits the latest value observed in each [periodNanos] sampling interval.
 *
 * If upstream completes between ticks, the final pending value is emitted once before completion.
 */
public fun <T> Flow<T>.sampleWithClock(
  periodNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<T> {
  require(periodNanos in 1L..MonotonicClock.MAX_SAFE_INTERVAL_NANOS) {
    "periodNanos must be within the safe positive monotonic interval"
  }
  return channelFlow {
    val unset = Any()
    val latest = AtomicReference<Any?>(unset)
    val completed = CompletableDeferred<Unit>()
    val ticks = Channel<Unit>(Channel.CONFLATED)

    val producer = launch {
      try {
        this@sampleWithClock.collect { value ->
          latest.set(value)
        }
      } finally {
        completed.complete(Unit)
      }
    }
    val ticker = launch {
      var deadline = clock.nowNanos() + periodNanos
      while (true) {
        clock.awaitUntil(deadline)
        if (ticks.trySend(Unit).isFailure) return@launch
        deadline += periodNanos
      }
    }

    try {
      while (true) {
        val tick = select<Boolean> {
          ticks.onReceiveCatching { !it.isClosed }
          completed.onAwait { false }
        }
        if (!tick) break
        val value = latest.getAndSet(unset)
        if (value !== unset) {
          @Suppress("UNCHECKED_CAST")
          send(value as T)
        }
      }
      producer.join()
      val finalValue = latest.getAndSet(unset)
      if (finalValue !== unset) {
        @Suppress("UNCHECKED_CAST")
        send(finalValue as T)
      }
    } finally {
      ticker.cancel()
      producer.cancel()
      ticker.join()
      producer.join()
      ticks.cancel()
    }
  }
}.buffer(Channel.RENDEZVOUS)

/** Alias emphasizing that each sampling tick emits only the latest observed value. */
public fun <T> Flow<T>.sampleLatest(
  periodNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<T> = sampleWithClock(periodNanos, clock)

/** Emits the most recent value at a fixed cadence; equivalent to [sampleWithClock]. */
public fun <T> Flow<T>.throttleLatest(
  periodNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<T> = sampleWithClock(periodNanos, clock)

/** Emits only the most recent value after [timeoutNanos] without a newer upstream value. */
public fun <T> Flow<T>.debounceWithClock(
  timeoutNanos: Long,
  clock: MonotonicClock = MonotonicClock.SYSTEM,
): Flow<T> {
  require(timeoutNanos in 1L..MonotonicClock.MAX_SAFE_INTERVAL_NANOS) {
    "timeoutNanos must be within the safe positive monotonic interval"
  }
  return channelFlow {
    val input = Channel<T>(Channel.RENDEZVOUS)
    val timerSignals = Channel<Long>(Channel.CONFLATED)
    val producer = launch {
      try {
        this@debounceWithClock.collect { input.send(it) }
      } finally {
        input.close()
      }
    }

    data class Pending<T>(val generation: Long, val value: T)
    var pending: Pending<T>? = null
    var generation = 0L
    var timer: Job? = null
    var upstreamCompleted = false

    try {
      while (!upstreamCompleted || pending != null) {
        select<Unit> {
          if (!upstreamCompleted) {
            input.onReceiveCatching { result ->
              if (result.isClosed) {
                upstreamCompleted = true
              } else {
                val value = result.getOrThrow()
                generation++
                val token = generation
                pending = Pending(token, value)
                timer?.cancel()
                val deadline = clock.nowNanos() + timeoutNanos
                timer = launch {
                  clock.awaitUntil(deadline)
                  timerSignals.send(token)
                }
              }
            }
          }
          timerSignals.onReceive { token ->
            val current = pending
            if (current != null && current.generation == token) {
              pending = null
              timer = null
              send(current.value)
            }
          }
        }
      }
    } finally {
      timer?.cancel()
      producer.cancel()
      producer.join()
      input.cancel()
      timerSignals.cancel()
    }
  }
}.buffer(Channel.RENDEZVOUS)

private const val MAX_BATCH_SIZE: Int = 65_536
