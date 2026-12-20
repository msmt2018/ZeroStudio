package com.zerostudio.idea.editor.document.io.encoding

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.Charset
import java.util.Arrays

data class EncodingRoundTripReport(
  val supported: Boolean,
  val byteExact: Boolean,
  val sourceBytes: Int,
  val encodedBytes: Int,
  val reason: String?,
)

/**
 * Validates a bounded byte sample only. It never claims that a sample proves a
 * whole resource is lossless; callers must label the result as sample evidence.
 */
class EncodingRoundTripValidator(private val maximumSampleBytes: Int = 1024 * 1024) {
  init { require(maximumSampleBytes > 0) }

  fun validateSample(bytes: ByteArray, charset: Charset): EncodingRoundTripReport {
    require(bytes.size <= maximumSampleBytes) { "Round-trip sample exceeds configured bound" }
    return try {
      val decoder = charset.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      val text = decoder.decode(ByteBuffer.wrap(bytes))
      val encoder = charset.newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
      val encoded = encoder.encode(text)
      val result = ByteArray(encoded.remaining())
      encoded.get(result)
      val exact = Arrays.equals(bytes, result)
      EncodingRoundTripReport(true, exact, bytes.size, result.size,
        if (exact) null else "Decoded text re-encoded to different bytes")
    } catch (failure: Exception) {
      EncodingRoundTripReport(false, false, bytes.size, 0, failure.message ?: failure.javaClass.simpleName)
    }
  }
}