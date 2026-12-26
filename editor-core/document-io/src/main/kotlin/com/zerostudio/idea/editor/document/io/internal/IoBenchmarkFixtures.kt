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
    private var remainingBlocks = repetitions
    // Force the first read through the block-boundary transition. Otherwise the
    // initial block is emitted without decrementing repetitions, producing N + 1 blocks.
    private var offset = block.size

    override fun read(): Int {
      while (offset >= block.size) {
        if (remainingBlocks <= 0L || block.isEmpty()) return -1
        remainingBlocks--
        offset = 0
      }
      return block[offset++].toInt() and 0xFF
    }

    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
      require(off >= 0 && len >= 0 && off + len <= buffer.size)
      if (len == 0) return 0
      val first = read()
      if (first < 0) return -1
      buffer[off] = first.toByte()
      var count = 1
      while (count < len) {
        val next = read()
        if (next < 0) break
        buffer[off + count++] = next.toByte()
      }
      return count
    }
  }
}
