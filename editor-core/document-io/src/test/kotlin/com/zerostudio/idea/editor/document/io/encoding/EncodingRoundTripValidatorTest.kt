package com.zerostudio.idea.editor.document.io.encoding

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncodingRoundTripValidatorTest {
  @Test fun utf8SampleIsByteExact() {
    val bytes = "文本\neditor".toByteArray(Charsets.UTF_8)
    val report = EncodingRoundTripValidator().validateSample(bytes, Charsets.UTF_8)
    assertTrue(report.supported)
    assertTrue(report.byteExact)
  }

  @Test fun malformedUtf8IsRejected() {
    val report = EncodingRoundTripValidator().validateSample(byteArrayOf(0xC3.toByte(), 0x28), Charsets.UTF_8)
    assertFalse(report.supported)
    assertFalse(report.byteExact)
  }
}