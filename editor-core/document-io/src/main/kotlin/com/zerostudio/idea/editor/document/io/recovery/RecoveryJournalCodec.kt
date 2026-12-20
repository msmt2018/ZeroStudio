package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32

class RecoveryJournalCodec(
  private val maximumRecordBytes: Int = 16 * 1024 * 1024,
) {
  init { require(maximumRecordBytes >= 1024) }

  fun encode(record: RecoveryRecord): ByteArray {
    require(record.edits.size <= MAX_EDITS) { "Recovery edit count exceeds limit" }
    val payloadBytes = ByteArrayOutputStream()
    DataOutputStream(payloadBytes).use { out ->
      out.writeString(record.documentId.value)
      out.writeString(record.sourceUri)
      out.writeNullableString(record.sourceBaseRevision)
      out.writeLong(record.sequence)
      out.writeString(record.transactionId)
      out.writeLong(record.baseVersion.value)
      out.writeLong(record.resultVersion.value)
      out.writeInt(record.origin.ordinal)
      out.writeBoolean(record.isFullReplacement)
      out.writeNullableString(record.fullReplacementCheckpoint)
      out.writeInt(record.edits.size)
      record.edits.forEach { edit ->
        out.writeLong(edit.range.start.byteOffset)
        out.writeLong(edit.range.end.byteOffset)
        out.writeString(edit.replacement)
      }
    }
    val payload = payloadBytes.toByteArray()
    require(payload.size <= maximumRecordBytes) { "Recovery record exceeds maximum size" }
    val checksum = CRC32().apply { update(payload) }.value
    val framed = ByteArrayOutputStream(payload.size + 18)
    DataOutputStream(framed).use { out ->
      out.writeInt(MAGIC)
      out.writeShort(SCHEMA_VERSION)
      out.writeInt(payload.size)
      out.write(payload)
      out.writeLong(checksum)
    }
    return framed.toByteArray()
  }

  fun readRecord(input: InputStream): RecoveryRecord? {
    val header = ByteArray(10)
    val first = input.read()
    if (first < 0) return null
    header[0] = first.toByte()
    readFully(input, header, 1, 9)
    val headerInput = DataInputStream(ByteArrayInputStream(header))
    require(headerInput.readInt() == MAGIC) { "Invalid recovery journal magic" }
    require(headerInput.readUnsignedShort() == SCHEMA_VERSION) { "Unsupported recovery journal schema" }
    val length = headerInput.readInt()
    require(length in 1..maximumRecordBytes) { "Invalid recovery record length: $length" }
    val payload = ByteArray(length)
    readFully(input, payload, 0, length)
    val checksumBytes = ByteArray(8)
    readFully(input, checksumBytes, 0, 8)
    val expected = DataInputStream(ByteArrayInputStream(checksumBytes)).readLong()
    val actual = CRC32().apply { update(payload) }.value
    require(actual == expected) { "Recovery record checksum mismatch" }
    return decodePayload(payload)
  }

  private fun decodePayload(payload: ByteArray): RecoveryRecord {
    DataInputStream(ByteArrayInputStream(payload)).use { input ->
      val documentId = DocumentId(input.readString())
      val sourceUri = input.readString()
      val sourceRevision = input.readNullableString()
      val sequence = input.readLong()
      val transactionId = input.readString()
      val baseVersion = DocumentVersion(input.readLong())
      val resultVersion = DocumentVersion(input.readLong())
      val originIndex = input.readInt()
      require(originIndex in EditOrigin.entries.indices) { "Unknown edit origin" }
      val fullReplacement = input.readBoolean()
      val checkpoint = input.readNullableString()
      val editCount = input.readInt()
      require(editCount in 0..MAX_EDITS) { "Invalid recovery edit count" }
      val edits = ArrayList<TextEdit>(editCount)
      repeat(editCount) {
        val start = input.readLong()
        val end = input.readLong()
        edits += TextEdit(TextRange(TextOffset(start), TextOffset(end)), input.readString())
      }
      require(input.available() == 0) { "Trailing recovery record payload" }
      return RecoveryRecord(
        documentId, sourceUri, sourceRevision, sequence, transactionId,
        baseVersion, resultVersion, EditOrigin.entries[originIndex], edits,
        fullReplacement, checkpoint,
      )
    }
  }

  private fun DataOutputStream.writeString(value: String) {
    val bytes = value.toByteArray(StandardCharsets.UTF_8)
    require(bytes.size <= maximumRecordBytes)
    writeInt(bytes.size)
    write(bytes)
  }

  private fun DataOutputStream.writeNullableString(value: String?) {
    writeBoolean(value != null)
    if (value != null) writeString(value)
  }

  private fun DataInputStream.readString(): String {
    val length = readInt()
    require(length in 0..maximumRecordBytes) { "Invalid string length" }
    val bytes = ByteArray(length)
    readFully(bytes)
    return String(bytes, StandardCharsets.UTF_8)
  }

  private fun DataInputStream.readNullableString(): String? = if (readBoolean()) readString() else null

  private fun readFully(input: InputStream, bytes: ByteArray, offset: Int, length: Int) {
    var cursor = offset
    val end = offset + length
    while (cursor < end) {
      val count = input.read(bytes, cursor, end - cursor)
      if (count < 0) throw EOFException("Truncated recovery journal record")
      if (count == 0) {
        val single = input.read()
        if (single < 0) throw EOFException("Truncated recovery journal record")
        bytes[cursor++] = single.toByte()
      } else cursor += count
    }
  }

  companion object {
    private const val MAGIC = 0x5A524A31
    private const val SCHEMA_VERSION = 1
    private const val MAX_EDITS = 100_000
  }
}