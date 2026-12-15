package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.model.DocumentId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingStateCodecTest {
  private val codec = FoldingStateCodec()

  @Test
  fun roundTripsDeterministicallyWithUnicodeAndSortedIds() {
    val record = FoldingPersistenceRecord(
      DocumentId("file:零/studio"),
      setOf("z-last", "函数:入口", "a-first"),
      setOf("函数:入口", "a-first"),
    )
    val encoded = codec.encode(record)
    val decoded = codec.decode(encoded)
    assertEquals(record.documentId, decoded.documentId)
    assertEquals(record.knownRegionIds, decoded.knownRegionIds)
    assertEquals(record.collapsedRegionIds, decoded.collapsedRegionIds)
    assertTrue(encoded.contentEquals(codec.encode(decoded)))
  }

  @Test
  fun rejectsChecksumCorruptionAndTrailingBytes() {
    val encoded = codec.encode(record())
    val corrupted = encoded.copyOf().also {
      it[it.lastIndex - 8] = (it[it.lastIndex - 8].toInt() xor 0x40).toByte()
    }
    assertThrows(IllegalArgumentException::class.java) { codec.decode(corrupted) }
    assertThrows(IllegalArgumentException::class.java) {
      codec.decode(encoded.copyOf(encoded.size + 1))
    }
  }

  @Test
  fun rejectsCollapsedIdsOutsideKnownSetAndBlankIds() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldingPersistenceRecord(DocumentId("doc"), setOf("a"), setOf("b"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      FoldingPersistenceRecord(DocumentId("doc"), setOf(""), emptySet())
    }
  }

  @Test
  fun rejectsOversizedAndMalformedRecords() {
    assertThrows(IllegalArgumentException::class.java) {
      codec.decode(ByteArray(FoldingStateCodec.MAX_RECORD_BYTES + 1))
    }
    assertThrows(IllegalArgumentException::class.java) { codec.decode(byteArrayOf(1, 2, 3)) }
  }

  private fun record() = FoldingPersistenceRecord(
    DocumentId("document"), setOf("outer", "inner"), setOf("outer"),
  )
}
