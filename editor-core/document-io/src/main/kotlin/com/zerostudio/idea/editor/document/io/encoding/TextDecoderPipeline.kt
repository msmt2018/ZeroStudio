package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import kotlin.coroutines.coroutineContext

data class DecodeStatistics(val bytesRead: Long, val decodedCharacters: Long)

class TextDecoderPipeline(private val chunkCharacters: Int = 64 * 1024) {
  init { require(chunkCharacters > 0) }

  suspend fun decode(
    input: InputStream,
    charset: Charset,
    invalidPolicy: InvalidByteSequencePolicy,
    unmappablePolicy: UnmappableCharacterPolicy,
    onChunk: (String) -> Unit,
  ): DecodeStatistics = withContext(Dispatchers.IO) {
    val decoder = charset.newDecoder()
      .onMalformedInput(invalidPolicy.toAction())
      .onUnmappableCharacter(unmappablePolicy.toAction())
    var characters = 0L
    var approximateBytes = 0L
    InputStreamReader(input, decoder).use { reader ->
      val buffer = CharArray(chunkCharacters)
      while (true) {
        coroutineContext.ensureActive()
        val count = reader.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        val chunk = String(buffer, 0, count)
        onChunk(chunk)
        characters = Math.addExact(characters, count.toLong())
        approximateBytes = Math.addExact(approximateBytes, charset.newEncoder().averageBytesPerChar().toLong() * count)
      }
    }
    DecodeStatistics(approximateBytes, characters)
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