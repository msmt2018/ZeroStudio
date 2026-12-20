package com.zerostudio.idea.editor.document.io.benchmark

import com.zerostudio.idea.editor.document.io.internal.IoMetricsRecorder
import com.zerostudio.idea.editor.document.io.internal.StreamCopyEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream

class DocumentOpenBenchmark {
  @Test fun recordsBoundedStreamingCopyMetrics() = runBlocking {
    val size = 8L * 1024L * 1024L
    var remaining = size
    val input = object : InputStream() {
      override fun read(): Int = if (remaining-- > 0L) 65 else -1
      override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining <= 0L) return -1
        val count = minOf(length.toLong(), remaining).toInt()
        java.util.Arrays.fill(buffer, offset, offset + count, 65.toByte())
        remaining -= count
        return count
      }
    }
    var bytes = 0L
    val output = object : OutputStream() {
      override fun write(value: Int) { bytes++ }
      override fun write(buffer: ByteArray, offset: Int, length: Int) { bytes += length }
    }
    val metrics = IoMetricsRecorder()
    val start = System.nanoTime()
    val copied = StreamCopyEngine().copy(input, output)
    metrics.record("open-copy", System.nanoTime() - start, copied)
    assertEquals(size, copied)
    assertEquals(size, bytes)
    assertEquals(1L, metrics.snapshot().getValue("open-copy").operationCount)
  }
}