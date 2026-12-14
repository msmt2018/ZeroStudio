package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.model.DocumentId
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.util.Collections
import java.util.TreeSet
import java.util.zip.CRC32

/** Durable stable IDs, including known-but-expanded regions, independent of document version. */
class FoldingPersistenceRecord(
  val documentId: DocumentId,
  knownRegionIds: Set<String>,
  collapsedRegionIds: Set<String>,
) {
  val knownRegionIds: Set<String> = Collections.unmodifiableSet(TreeSet(knownRegionIds))
  val collapsedRegionIds: Set<String> = Collections.unmodifiableSet(TreeSet(collapsedRegionIds))

  init {
    require(this.knownRegionIds.size <= FoldingStateCodec.MAX_REGION_IDS)
    require(this.collapsedRegionIds.size <= FoldingStateCodec.MAX_REGION_IDS)
    require(this.knownRegionIds.none(String::isBlank))
    require(this.collapsedRegionIds.all { it in this.knownRegionIds }) {
      "Persisted collapsed IDs must be included in the known-region set"
    }
  }
}

/**
 * Deterministic, bounded, schema-versioned binary codec with strict UTF-8 and CRC32 integrity.
 * Decode rejects malformed, oversized, duplicate, truncated and trailing data.
 */
class FoldingStateCodec {
  fun encode(record: FoldingPersistenceRecord): ByteArray {
    var estimatedSize = MIN_RECORD_BYTES
    estimatedSize = Math.addExact(
      estimatedSize,
      utf8Length(record.documentId.value, MAX_DOCUMENT_ID_BYTES),
    )
    (record.knownRegionIds.asSequence() + record.collapsedRegionIds.asSequence()).forEach { id ->
      estimatedSize = Math.addExact(estimatedSize, 4 + utf8Length(id, MAX_REGION_ID_BYTES))
    }
    require(estimatedSize <= MAX_RECORD_BYTES) {
      "Folding persistence record exceeds the maximum encoded size"
    }

    val bodyStream = ByteArrayOutputStream(estimatedSize - CHECKSUM_BYTES)
    DataOutputStream(bodyStream).use { output ->
      output.writeInt(MAGIC)
      output.writeShort(SCHEMA_VERSION)
      writeString(output, record.documentId.value, MAX_DOCUMENT_ID_BYTES)
      output.writeInt(record.knownRegionIds.size)
      record.knownRegionIds.forEach { writeString(output, it, MAX_REGION_ID_BYTES) }
      output.writeInt(record.collapsedRegionIds.size)
      record.collapsedRegionIds.forEach { writeString(output, it, MAX_REGION_ID_BYTES) }
    }
    val body = bodyStream.toByteArray()
    require(body.size + CHECKSUM_BYTES <= MAX_RECORD_BYTES) {
      "Folding persistence record exceeds the maximum encoded size"
    }
    val checksum = CRC32().apply { update(body) }.value
    return ByteArrayOutputStream(body.size + CHECKSUM_BYTES).also { stream ->
      stream.write(body)
      DataOutputStream(stream).writeLong(checksum)
    }.toByteArray()
  }

  fun decode(encoded: ByteArray): FoldingPersistenceRecord {
    require(encoded.size in MIN_RECORD_BYTES..MAX_RECORD_BYTES) {
      "Folding persistence record has an invalid size"
    }
    val bodyLength = encoded.size - CHECKSUM_BYTES
    val body = encoded.copyOfRange(0, bodyLength)
    val expectedChecksum = DataInputStream(
      ByteArrayInputStream(encoded, bodyLength, CHECKSUM_BYTES),
    ).readLong()
    val actualChecksum = CRC32().apply { update(body) }.value
    require(expectedChecksum == actualChecksum) { "Folding persistence checksum mismatch" }

    try {
      DataInputStream(ByteArrayInputStream(body)).use { input ->
        require(input.readInt() == MAGIC) { "Invalid folding persistence magic" }
        val schema = input.readUnsignedShort()
        require(schema == SCHEMA_VERSION) { "Unsupported folding persistence schema: " + schema }
        val documentId = DocumentId(readString(input, MAX_DOCUMENT_ID_BYTES))
        val known = TreeSet<String>()
        repeat(readCount(input)) {
          require(known.add(readString(input, MAX_REGION_ID_BYTES))) {
            "Duplicate persisted folding region ID"
          }
        }
        val collapsed = TreeSet<String>()
        repeat(readCount(input)) {
          require(collapsed.add(readString(input, MAX_REGION_ID_BYTES))) {
            "Duplicate persisted collapsed region ID"
          }
        }
        require(input.available() == 0) { "Trailing data in folding persistence record" }
        return FoldingPersistenceRecord(documentId, known, collapsed)
      }
    } catch (failure: IllegalArgumentException) {
      throw failure
    } catch (failure: Exception) {
      throw IllegalArgumentException("Malformed folding persistence record", failure)
    }
  }

  private fun utf8Length(value: String, maxBytes: Int): Int {
    require(value.isNotBlank())
    val length = try {
      StandardCharsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .encode(CharBuffer.wrap(value)).remaining()
    } catch (failure: CharacterCodingException) {
      throw IllegalArgumentException("Folding persistence strings must be valid Unicode", failure)
    }
    require(length in 1..maxBytes) { "Folding persistence string exceeds its byte limit" }
    return length
  }

  private fun writeString(output: DataOutputStream, value: String, maxBytes: Int) {
    require(value.isNotBlank())
    val bytes = try {
      val encoded = StandardCharsets.UTF_8.newEncoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .encode(CharBuffer.wrap(value))
      ByteArray(encoded.remaining()).also { encoded.get(it) }
    } catch (failure: CharacterCodingException) {
      throw IllegalArgumentException("Folding persistence strings must be valid Unicode", failure)
    }
    require(bytes.isNotEmpty() && bytes.size <= maxBytes) {
      "Folding persistence string exceeds its byte limit"
    }
    output.writeInt(bytes.size)
    output.write(bytes)
  }

  private fun readString(input: DataInputStream, maxBytes: Int): String {
    val length = input.readInt()
    require(length in 1..maxBytes) { "Invalid folding persistence string length" }
    val bytes = ByteArray(length)
    input.readFully(bytes)
    return try {
      StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes))
        .toString()
    } catch (failure: CharacterCodingException) {
      throw IllegalArgumentException("Malformed UTF-8 in folding persistence record", failure)
    }.also { require(it.isNotBlank()) }
  }

  private fun readCount(input: DataInputStream): Int =
    input.readInt().also {
      require(it in 0..MAX_REGION_IDS) { "Invalid folding persistence region count" }
    }

  companion object {
    const val SCHEMA_VERSION = 1
    const val MAX_REGION_IDS = 65_536
    const val MAX_REGION_ID_BYTES = 1_024
    const val MAX_DOCUMENT_ID_BYTES = 4_096
    const val MAX_RECORD_BYTES = 4 * 1024 * 1024
    private const val MAGIC = 0x5A53464C
    private const val CHECKSUM_BYTES = 8
    private const val MIN_RECORD_BYTES = 4 + 2 + 4 + 1 + 4 + 4 + CHECKSUM_BYTES
  }
}
