package com.zerostudio.idea.editor.document.io.external

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream

class ExternalFingerprintTest {
  @Test fun calculatesStableSha256AndByteCount() = runBlocking {
    val bytes = "fingerprint".toByteArray()
    val first = ExternalFingerprintCalculator.calculate(ByteArrayInputStream(bytes))
    val second = ExternalFingerprintCalculator.calculate(ByteArrayInputStream(bytes))
    assertEquals(first, second)
    assertEquals(bytes.size.toLong(), first.bytesRead)
    assertEquals("SHA-256", first.algorithm)
  }
}