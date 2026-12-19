package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.internal.StreamCopyEngine
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream

class DocumentIo100MiBTest {
  @Test fun copiesOneHundredMiBWithBoundedBuffers() = runBlocking {
    val size = 100L * 1024L * 1024L
    val input = object : InputStream() {
      private var remaining = size
      override fun read(): Int {
        if (remaining == 0L) return -1
        remaining--
        return 0x41
      }
      override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (remaining == 0L) return -1
        val count = minOf(length.toLong(), remaining).toInt()
        java.util.Arrays.fill(buffer, offset, offset + count, 0x41.toByte())
        remaining -= count
        return count
      }
    }
    var written = 0L
    val output = object : OutputStream() {
      override fun write(value: Int) { written++ }
      override fun write(buffer: ByteArray, offset: Int, length: Int) { written += length }
    }
    assertEquals(size, StreamCopyEngine(128 * 1024).copy(input, output))
    assertEquals(size, written)
  }
}