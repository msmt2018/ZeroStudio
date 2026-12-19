package com.zerostudio.idea.editor.document.io.external

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class ExternalChangeDebouncer(private val minimumIntervalMillis: Long = 300L) {
  private val lastAccepted = ConcurrentHashMap<String, AtomicLong>()
  init { require(minimumIntervalMillis >= 0L) }

  fun shouldProcess(key: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
    require(key.isNotBlank() && nowMillis >= 0L)
    val clock = lastAccepted.computeIfAbsent(key) { AtomicLong(Long.MIN_VALUE) }
    while (true) {
      val previous = clock.get()
      if (previous != Long.MIN_VALUE && nowMillis - previous < minimumIntervalMillis) return false
      if (clock.compareAndSet(previous, nowMillis)) return true
    }
  }

  fun remove(key: String) { lastAccepted.remove(key) }
  fun clear() { lastAccepted.clear() }
}