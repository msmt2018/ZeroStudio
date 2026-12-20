package com.zerostudio.idea.editor.document.io.internal

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

class StreamCopyEngine(private val bufferSize: Int = 128 * 1024) {
  init { require(bufferSize > 0) }

  suspend fun copy(input: InputStream, output: OutputStream): Long = withContext(Dispatchers.IO) {
    val buffer = ByteArray(bufferSize)
    var total = 0L
    while (true) {
      coroutineContext.ensureActive()
      val count = input.read(buffer)
      when {
        count < 0 -> break
        count == 0 -> {
          val single = input.read()
          if (single < 0) break
          output.write(single)
          total = Math.addExact(total, 1L)
        }
        else -> {
          output.write(buffer, 0, count)
          total = Math.addExact(total, count.toLong())
        }
      }
    }
    output.flush()
    total
  }
}