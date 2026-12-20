package com.zerostudio.idea.editor.document.io.save

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Serializes operations targeting the same canonical provider resource. */
class SaveOperationRegistry {
  private class Entry {
    val mutex = Mutex()
    val users = AtomicInteger(0)
  }
  private val entries = ConcurrentHashMap<String, Entry>()

  suspend fun <T> withTarget(targetKey: String, block: suspend () -> T): T {
    require(targetKey.isNotBlank())
    val entry = entries.compute(targetKey) { _, current ->
      (current ?: Entry()).also { it.users.incrementAndGet() }
    }!!
    try {
      return entry.mutex.withLock { block() }
    } finally {
      if (entry.users.decrementAndGet() == 0) entries.remove(targetKey, entry)
    }
  }

  fun activeTargetCount(): Int = entries.size
}