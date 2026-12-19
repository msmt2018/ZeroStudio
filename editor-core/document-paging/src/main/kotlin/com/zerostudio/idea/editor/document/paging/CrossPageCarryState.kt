package com.zerostudio.idea.editor.document.paging

/**
 * Bounded continuation data passed between adjacent page consumers.
 *
 * Carry data is transport-neutral: it records an incomplete UTF-8 scalar, a pending CR at an
 * EOL boundary, and opaque parser/token continuation bytes. It does not store document text
 * beyond the at-most-three-byte UTF-8 prefix and caller-configured opaque payload limits.
 */
data class CrossPageCarryState(
  val pendingUtf8Bytes: ByteArray = byteArrayOf(),
  val pendingCarriageReturn: Boolean = false,
  val parserContinuation: ByteArray = byteArrayOf(),
  val tokenContinuation: ByteArray = byteArrayOf(),
  val maximumParserContinuationBytes: Int = DEFAULT_MAX_CONTINUATION_BYTES,
  val maximumTokenContinuationBytes: Int = DEFAULT_MAX_CONTINUATION_BYTES,
) {
  init {
    require(pendingUtf8Bytes.size <= MAX_UTF8_PREFIX_BYTES) {
      "An incomplete UTF-8 scalar prefix cannot exceed three bytes"
    }
    require(maximumParserContinuationBytes >= 0)
    require(maximumTokenContinuationBytes >= 0)
    require(parserContinuation.size <= maximumParserContinuationBytes) {
      "Parser continuation exceeds its configured bound"
    }
    require(tokenContinuation.size <= maximumTokenContinuationBytes) {
      "Token continuation exceeds its configured bound"
    }
    require(isPotentialUtf8Prefix(pendingUtf8Bytes)) {
      "Pending UTF-8 bytes must form a valid incomplete scalar prefix"
    }
  }

  /** Defensive copies prevent callers mutating the state after it crosses a page boundary. */
  fun copyForNextPage(): CrossPageCarryState = copy(
    pendingUtf8Bytes = pendingUtf8Bytes.copyOf(),
    parserContinuation = parserContinuation.copyOf(),
    tokenContinuation = tokenContinuation.copyOf(),
  )

  override fun equals(other: Any?): Boolean {
    if (this === other) return true
    if (other !is CrossPageCarryState) return false
    return pendingUtf8Bytes.contentEquals(other.pendingUtf8Bytes) &&
      pendingCarriageReturn == other.pendingCarriageReturn &&
      parserContinuation.contentEquals(other.parserContinuation) &&
      tokenContinuation.contentEquals(other.tokenContinuation) &&
      maximumParserContinuationBytes == other.maximumParserContinuationBytes &&
      maximumTokenContinuationBytes == other.maximumTokenContinuationBytes
  }

  override fun hashCode(): Int {
    var result = pendingUtf8Bytes.contentHashCode()
    result = 31 * result + pendingCarriageReturn.hashCode()
    result = 31 * result + parserContinuation.contentHashCode()
    result = 31 * result + tokenContinuation.contentHashCode()
    result = 31 * result + maximumParserContinuationBytes
    result = 31 * result + maximumTokenContinuationBytes
    return result
  }

  companion object {
    const val MAX_UTF8_PREFIX_BYTES = 3
    const val DEFAULT_MAX_CONTINUATION_BYTES = 4 * 1024

    private fun isPotentialUtf8Prefix(bytes: ByteArray): Boolean {
      if (bytes.isEmpty()) return true
      val first = bytes[0].toInt() and 0xFF
      val expected = when {
        first in 0xC2..0xDF -> 2
        first in 0xE0..0xEF -> 3
        first in 0xF0..0xF4 -> 4
        else -> return false
      }
      if (bytes.size >= expected) return false
      for (index in 1 until bytes.size) {
        val value = bytes[index].toInt() and 0xFF
        if (value !in 0x80..0xBF) return false
        // Reject prefixes that could only decode to overlong, surrogate, or out-of-range values.
        if (index == 1 && first == 0xE0 && value < 0xA0) return false
        if (index == 1 && first == 0xED && value >= 0xA0) return false
        if (index == 1 && first == 0xF0 && value < 0x90) return false
        if (index == 1 && first == 0xF4 && value >= 0x90) return false
      }
      return true
    }
  }
}
