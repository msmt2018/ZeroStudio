package com.zerostudio.idea.editor.document.io.internal

import java.io.InputStream
import java.nio.charset.Charset

/** Synthetic bounded fixture factories; no large binary fixture is checked into source control. */
object IoBenchmarkFixtures {
  fun repeatedLines(
    line: String,
    lineCount: Int,
    lineEnding: String = "\n",
    charset: Charset = Charsets.UTF_8,
  ): InputStream {
    require(lineCount >= 0)
    require(lineEnding.isNotEmpty())
    val encodedLine = (line + lineEnding).toByteArray(charset)
    return RepeatedByteArrayInputStream(encodedLine, lineCount.toLong())
  }

  fun repeatedBytes(block: ByteArray, repetitions: Long): InputStream {
    require(repetitions >= 0L)
    return RepeatedByteArrayInputStream(block.copyOf(), repetitions)
  }

  private class RepeatedByteArrayInputStream(
    private val block: ByteArray,
    repetitions: Long,
  ) : InputStream() {
    private val totalBytes = Math.multiplyExact(block.size.toLong(), repetitions)
    private var position = 0L

    override fun read(): Int {
      if (position >= totalBytes || block.isEmpty()) return -1
      val value = block[(position % block.size.toLong()).toInt()].toInt() and 0xFF
      position++
      return value
    }

    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
      if (off < 0 || len < 0 || len > buffer.size - off) {
        throw IndexOutOfBoundsException("off=$off len=$len size=${buffer.size}")
      }
      if (len == 0) return 0
      if (position >= totalBytes || block.isEmpty()) return -1

      val count = minOf(len.toLong(), totalBytes - position).toInt()
      var copied = 0
      while (copied < count) {
        val blockOffset = (position % block.size.toLong()).toInt()
        val chunk = minOf(count - copied, block.size - blockOffset)
        block.copyInto(
          destination = buffer,
          destinationOffset = off + copied,
          startIndex = blockOffset,
          endIndex = blockOffset + chunk,
        )
        copied += chunk
        position += chunk.toLong()
      }
      return count
    }
  }
}
