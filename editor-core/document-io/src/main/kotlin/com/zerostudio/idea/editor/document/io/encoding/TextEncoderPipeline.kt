package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.MalformedInputException

class TextEncoderPipeline(private val outputBufferBytes: Int = 64 * 1024) {
  init { require(outputBufferBytes >= 8) }

  fun session(
    output: OutputStream,
    charset: Charset,
    bom: TextBom,
    replaceUnmappable: Boolean = false,
  ): Session {
    BomCodec.write(output, bom)
    return Session(output, charset, outputBufferBytes, replaceUnmappable, BomCodec.byteLength(bom).toLong())
  }

  class Session internal constructor(
    private val output: OutputStream,
    charset: Charset,
    outputBufferBytes: Int,
    replaceUnmappable: Boolean,
    initialBomBytes: Long,
  ) {
    private val encoder = charset.newEncoder()
      .onMalformedInput(if (replaceUnmappable) CodingErrorAction.REPLACE else CodingErrorAction.REPORT)
      .onUnmappableCharacter(if (replaceUnmappable) CodingErrorAction.REPLACE else CodingErrorAction.REPORT)
    private val bytes = ByteBuffer.allocate(outputBufferBytes)
    private var pendingHighSurrogate: Char? = null
    private var finished = false
    var bytesWritten: Long = initialBomBytes
      private set

    fun write(text: CharSequence) {
      check(!finished) { "Encoder session is finalized" }
      if (text.isEmpty() && pendingHighSurrogate == null) return
      val combined = StringBuilder(text.length + 1)
      val pending = pendingHighSurrogate
      if (pending != null) {
        if (text.isEmpty() || !text[0].isLowSurrogate()) throw MalformedInputException(1)
        combined.append(pending)
        combined.append(text[0])
        combined.append(text.subSequence(1, text.length))
        pendingHighSurrogate = null
      } else {
        combined.append(text)
      }
      if (combined.isNotEmpty() && combined.last().isHighSurrogate()) {
        pendingHighSurrogate = combined.last()
        combined.setLength(combined.length - 1)
      }
      if (combined.isNotEmpty()) encodeChunk(combined)
    }

    fun finish() {
      if (finished) return
      if (pendingHighSurrogate != null) throw MalformedInputException(1)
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

    private fun encodeChunk(text: CharSequence) {
      val chars = CharBuffer.wrap(text)
      while (true) {
        val result = encoder.encode(chars, bytes, false)
        drain()
        if (result.isError) result.throwException()
        if (!result.isOverflow) {
          check(!chars.hasRemaining()) { "Charset encoder left unconsumed characters" }
          break
        }
      }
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