package com.zerostudio.idea.editor.document.io.internal

import kotlinx.coroutines.ensureActive
import java.io.InputStream
import kotlin.coroutines.coroutineContext

class BoundedInputReader(
  private val input: InputStream,
  private val pool: IoBufferPool = IoBufferPool(),
) {
  suspend fun readAll(consumer: suspend (ByteArray, Int) -> Unit): Long {
    var total = 0L
    pool.acquire().use { lease ->
      while (true) {
        coroutineContext.ensureActive()
        val count = input.read(lease.bytes)
        when {
          count < 0 -> break
          count == 0 -> {
            val single = input.read()
            if (single < 0) break
            lease.bytes[0] = single.toByte()
            consumer(lease.bytes, 1)
            total = Math.addExact(total, 1L)
          }
          else -> {
            consumer(lease.bytes, count)
            total = Math.addExact(total, count.toLong())
          }
        }
      }
    }
    return total
  }
}