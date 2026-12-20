package com.zerostudio.idea.editor.document.io.external

import kotlinx.coroutines.delay
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class ExternalChangeDebouncer(private val quietPeriodMillis: Long = 300L) {
  private val lastEvent = ConcurrentHashMap<String, AtomicLong>()
  private val lastAccepted = ConcurrentHashMap<String, AtomicLong>()

  init { require(quietPeriodMillis >= 0L) }

  fun signal(key: String, nowMillis: Long = System.currentTimeMillis()) {
    require(key.isNotBlank() && nowMillis >= 0L)
    lastEvent.computeIfAbsent(key) { AtomicLong() }.set(nowMillis)
  }

  suspend fun awaitQuietPeriod(key: String) {
    require(key.isNotBlank())
    while (true) {
      val eventTime = lastEvent[key]?.get() ?: return
      val remaining = quietPeriodMillis - (System.currentTimeMillis() - eventTime)
      if (remaining <= 0L) {
        if (lastEvent[key]?.get() == eventTime) {
          lastAccepted.computeIfAbsent(key) { AtomicLong() }.set(eventTime)
          return
        }
      } else {
        delay(remaining)
      }
    }
  }

  fun shouldProcess(key: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
    require(key.isNotBlank() && nowMillis >= 0L)
    val clock = lastAccepted.computeIfAbsent(key) { AtomicLong(Long.MIN_VALUE) }
    while (true) {
      val previous = clock.get()
      if (previous != Long.MIN_VALUE && nowMillis - previous < quietPeriodMillis) return false
      if (clock.compareAndSet(previous, nowMillis)) return true
    }
  }

  fun remove(key: String) {
    lastEvent.remove(key)
    lastAccepted.remove(key)
  }

  fun clear() {
    lastEvent.clear()
    lastAccepted.clear()
  }
}