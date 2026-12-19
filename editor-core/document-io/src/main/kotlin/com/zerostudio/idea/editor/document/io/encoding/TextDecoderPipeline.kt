package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

data class DecodeStatistics(val bytesRead: Long, val decodedCharacters: Long)

class TextDecoderPipeline(
  private val chunkCharacters: Int = 64 * 1024,
  private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  init { require(chunkCharacters > 0) }

  suspend fun decode(
    input: InputStream,
    charset: Charset,
    invalidPolicy: InvalidByteSequencePolicy,
    unmappablePolicy: UnmappableCharacterPolicy,
    onProgress: ((bytesRead: Long, decodedCharacters: Long) -> Unit)? = null,
    onChunk: (String) -> Unit,
  ): DecodeStatistics = withContext(dispatcher) {
    val counter = AtomicLong()
    val counted = object : FilterInputStream(input) {
      override fun read(): Int = super.read().also { if (it >= 0) counter.incrementAndGet() }
      override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        super.read(buffer, offset, length).also { if (it > 0) counter.addAndGet(it.toLong()) }
    }
    val decoder = charset.newDecoder()
      .onMalformedInput(invalidPolicy.toAction())
      .onUnmappableCharacter(unmappablePolicy.toAction())
    var characters = 0L
    InputStreamReader(counted, decoder).use { reader ->
      val buffer = CharArray(chunkCharacters)
      while (true) {
        coroutineContext.ensureActive()
        val count = reader.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        onChunk(String(buffer, 0, count))
        characters = Math.addExact(characters, count.toLong())
        onProgress?.invoke(counter.get(), characters)
      }
    }
    DecodeStatistics(counter.get(), characters)
  }

  private fun InvalidByteSequencePolicy.toAction() = when (this) {
    InvalidByteSequencePolicy.REJECT -> CodingErrorAction.REPORT
    InvalidByteSequencePolicy.REPLACE -> CodingErrorAction.REPLACE
  }

  private fun UnmappableCharacterPolicy.toAction() = when (this) {
    UnmappableCharacterPolicy.REJECT -> CodingErrorAction.REPORT
    UnmappableCharacterPolicy.REPLACE -> CodingErrorAction.REPLACE
  }
}