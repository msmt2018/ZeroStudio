package com.zerostudio.idea.editor.document.io.internal

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

class IoBufferPool(
  private val bufferSize: Int = 128 * 1024,
  maximumBuffers: Int = 8,
) {
  private val pool = ArrayBlockingQueue<ByteArray>(maximumBuffers)
  init { require(bufferSize > 0 && maximumBuffers > 0) }

  fun acquire(): Lease = Lease(pool.poll() ?: ByteArray(bufferSize))

  inner class Lease internal constructor(val bytes: ByteArray) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    override fun close() {
      if (closed.compareAndSet(false, true) && bytes.size == bufferSize) {
        bytes.fill(0)
        pool.offer(bytes)
      }
    }
  }

  fun availableBuffers(): Int = pool.size
}