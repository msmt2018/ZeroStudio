package com.zerostudio.idea.editor.document.io.recovery

import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream

class RecoveryCrashFaultInjectionTest {
  @Test fun rejectsTruncatedJournalFrame() {
    val codec = RecoveryJournalCodec()
    assertThrows(java.io.EOFException::class.java) {
      codec.readRecord(ByteArrayInputStream(byteArrayOf(0x5A, 0x52)))
    }
  }
}