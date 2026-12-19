package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

class TextEncoderPipeline(private val outputBufferBytes: Int = 64 * 1024) {
  init { require(outputBufferBytes >= 8) }

  fun session(
    output: OutputStream,
    charset: Charset,
    bom: TextBom,
    replaceUnmappable: Boolean = false,
  ): Session {
    BomCodec.write(output, bom)
    return Session(output, charset, outputBufferBytes, replaceUnmappable)
  }

  class Session internal constructor(
    private val output: OutputStream,
    charset: Charset,
    outputBufferBytes: Int,
    replaceUnmappable: Boolean,
  ) {
    private val encoder = charset.newEncoder()
      .onMalformedInput(if (replaceUnmappable) CodingErrorAction.REPLACE else CodingErrorAction.REPORT)
      .onUnmappableCharacter(if (replaceUnmappable) CodingErrorAction.REPLACE else CodingErrorAction.REPORT)
    private val bytes = ByteBuffer.allocate(outputBufferBytes)
    private var finished = false
    var bytesWritten: Long = BomCodec.byteLength(com.zerostudio.idea.editor.api.model.TextBom.NONE).toLong()
      private set

    fun write(text: CharSequence) {
      check(!finished) { "Encoder session is finalized" }
      val chars = CharBuffer.wrap(text)
      while (true) {
        val result = encoder.encode(chars, bytes, false)
        drain()
        if (result.isError) result.throwException()
        if (!result.isOverflow) break
      }
    }

    fun finish() {
      if (finished) return
      val empty = CharBuffer.allocate(0)
      while (true) {
        val result = encoder.encode(empty, bytes, true)
        drain()
        if (result.isError) result.throwException()
        if (!result.isOverflow) break
      }
      while (true) {
        val result = encoder.flush(bytes)
        drain()
        if (result.isError) result.throwException()
        if (!result.isOverflow) break
      }
      output.flush()
      finished = true
    }

    private fun drain() {
      bytes.flip()
      if (bytes.hasRemaining()) {
        val count = bytes.remaining()
        val chunk = ByteArray(count)
        bytes.get(chunk)
        output.write(chunk)
        bytesWritten = Math.addExact(bytesWritten, count.toLong())
      }
      bytes.clear()
    }
  }
}