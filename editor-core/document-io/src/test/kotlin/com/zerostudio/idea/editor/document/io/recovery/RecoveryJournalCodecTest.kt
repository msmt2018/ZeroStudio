package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.*
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class RecoveryJournalCodecTest {
  @Test fun encodesAndDecodesBoundedTransaction() {
    val record = RecoveryRecord(
      DocumentId("doc"), "file:///sample", "r1", 1, "tx1",
      DocumentVersion(0), DocumentVersion(1), EditOrigin.USER,
      listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), "hello")),
    )
    val codec = RecoveryJournalCodec()
    val bytes = codec.encode(record)
    assertEquals(record, codec.readRecord(ByteArrayInputStream(bytes)))
    assertEquals(null, codec.readRecord(ByteArrayInputStream(ByteArray(0))))
  }
}