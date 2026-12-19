package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.ChangePayloadReference
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/**
 * Canonical SHA-256 digest of a committed change.
 *
 * The encoding is versioned, length-prefixed and type-marked. It does not use sentinel
 * separators, so arbitrary text (including NUL and every UTF-16 code unit) cannot alter
 * field boundaries. External payload bytes are verified by ChangePayloadStore.
 */
public data class JournalIntegrity(
  public val algorithm: String,
  public val hexDigest: String,
) {
  init {
    require(algorithm == ALGORITHM)
    require(hexDigest.length == 64 && hexDigest.all { it in '0'..'9' || it in 'a'..'f' })
  }

  public companion object {
    public const val ALGORITHM: String = "SHA-256"
    private const val FORMAT_VERSION: String = "flow-event-editor-journal-integrity-v2"
    private val HEX_CHARS: CharArray = "0123456789abcdef".toCharArray()

    public fun compute(change: DocumentChange): JournalIntegrity {
      val digest = MessageDigest.getInstance(ALGORITHM)
      val encoder = CanonicalDigestEncoder(digest)

      encoder.putString(FORMAT_VERSION)
      encoder.putString(change.documentId.value)
      encoder.putLong(change.streamGeneration.value)
      encoder.putLong(change.sequence.value)
      encoder.putLong(change.beforeRevision.value)
      encoder.putLong(change.afterRevision.value)
      encoder.putString(change.transactionId.value)
      encoder.putNullableString(change.projectId?.value)
      encoder.putNullableString(change.operationId?.value)
      encoder.putNullableString(change.sourceEditorInstanceId?.value)
      encoder.putString(change.origin.name)
      encoder.putBoolean(change.isFullReplacement)

      encoder.putInt(change.edits.size)
      change.edits.forEach { edit ->
        encoder.putLong(edit.range.start)
        encoder.putLong(edit.range.endExclusive)
        encoder.putLong(edit.insertedByteLength)
        encoder.putNullableString(edit.inlineReplacement)
        encoder.putPayloadReference(edit.payloadReference)
      }

      encoder.putPayloadReference(change.editBatchReference)

      encoder.putInt(change.changedRangesAfterCommit.size)
      change.changedRangesAfterCommit.forEach { range ->
        encoder.putLong(range.start)
        encoder.putLong(range.endExclusive)
      }

      val bytes = digest.digest()
      val hex = CharArray(bytes.size * 2)
      bytes.forEachIndexed { index, byte ->
        val unsigned = byte.toInt() and 0xff
        hex[index * 2] = HEX_CHARS[unsigned ushr 4]
        hex[index * 2 + 1] = HEX_CHARS[unsigned and 0x0f]
      }
      return JournalIntegrity(ALGORITHM, String(hex))
    }
  }
}

private class CanonicalDigestEncoder(
  private val digest: MessageDigest,
) {
  private val numberBuffer = ByteArray(Long.SIZE_BYTES)

  fun putBoolean(value: Boolean) {
    digest.update(if (value) 1.toByte() else 0.toByte())
  }

  fun putInt(value: Int) {
    numberBuffer[0] = (value ushr 24).toByte()
    numberBuffer[1] = (value ushr 16).toByte()
    numberBuffer[2] = (value ushr 8).toByte()
    numberBuffer[3] = value.toByte()
    digest.update(numberBuffer, 0, Int.SIZE_BYTES)
  }

  fun putLong(value: Long) {
    for (index in 0 until Long.SIZE_BYTES) {
      val shift = (Long.SIZE_BYTES - index - 1) * Byte.SIZE_BITS
      numberBuffer[index] = (value ushr shift).toByte()
    }
    digest.update(numberBuffer)
  }

  fun putString(value: String) {
    // UTF-16BE preserves every Kotlin String code unit, including unpaired surrogates.
    // The explicit byte length makes the following field boundary unambiguous.
    val bytes = value.toByteArray(StandardCharsets.UTF_16BE)
    putInt(bytes.size)
    digest.update(bytes)
  }

  fun putNullableString(value: String?) {
    if (value == null) {
      digest.update(0.toByte())
    } else {
      digest.update(1.toByte())
      putString(value)
    }
  }

  fun putPayloadReference(reference: ChangePayloadReference?) {
    if (reference == null) {
      digest.update(0.toByte())
      return
    }
    digest.update(1.toByte())
    putString(reference.resourceId.value)
    putLong(reference.byteLength)
    putString(reference.contentDigest)
    putString(reference.contentType.name)
  }
}
