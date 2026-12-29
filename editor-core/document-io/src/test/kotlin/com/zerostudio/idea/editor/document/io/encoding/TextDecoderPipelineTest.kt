package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.InvalidByteSequencePolicy
import com.zerostudio.idea.editor.api.encoding.UnmappableCharacterPolicy
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets

class TextDecoderPipelineTest {
  @Test fun decodesMultibyteUtf8AcrossSmallCharacterChunks() = runBlocking {
    val text = "A你好B"
    val chunks = ArrayList<String>()
    val result = TextDecoderPipeline(chunkCharacters = 1).decode(
      ByteArrayInputStream(text.toByteArray(StandardCharsets.UTF_8)),
      StandardCharsets.UTF_8,
      InvalidByteSequencePolicy.REJECT,
      UnmappableCharacterPolicy.REJECT,
    ) { chunks += it }
    assertEquals(text, chunks.joinToString(""))
    assertEquals(text.length.toLong(), result.decodedCharacters)
    assertEquals(text.toByteArray(StandardCharsets.UTF_8).size.toLong(), result.bytesRead)
  }

  @Test fun rejectsMalformedUtf8(): Unit = runBlocking {
    org.junit.Assert.assertThrows(java.nio.charset.MalformedInputException::class.java) {
      kotlinx.coroutines.runBlocking {
        TextDecoderPipeline().decode(
          ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28)),
          StandardCharsets.UTF_8,
          InvalidByteSequencePolicy.REJECT,
          UnmappableCharacterPolicy.REJECT,
        ) { }
      }
    }
    Unit
  }
}