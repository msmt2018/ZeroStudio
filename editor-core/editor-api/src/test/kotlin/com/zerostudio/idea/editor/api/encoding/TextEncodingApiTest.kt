package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextEncodingApiTest {
  private val registry = CompositeTextEncodingRegistry()

  @Test
  fun platformRegistryExposesRuntimeCharsetsAndAliases() {
    val utf8 = registry.resolve("utf8") as TextEncodingResolution.Found
    assertEquals("UTF-8", utf8.descriptor.id.canonicalName)
    assertNotNull(registry.charset(utf8.descriptor.id))
    assertTrue(registry.all().isNotEmpty())
  }

  @Test
  fun detectionInputDefensivelyCopiesBoundedSample() {
    val bytes = byteArrayOf(0x41, 0x42)
    val input = EncodingDetectionInput(bytes, 2, true)
    bytes[0] = 0x00
    assertEquals(0x41, input.copySample()[0].toInt())
  }

  @Test
  fun bomDetectorIdentifiesUtf8AndRecommendsInstalledCodec() = kotlinx.coroutines.runBlocking {
    val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 0x41)
    val service = CompositeTextEncodingDetectionService(
      registry,
      listOf(BomEncodingDetectionProvider()),
    )
    val report = service.detect(EncodingDetectionInput(bytes, 4, true))
    assertEquals(TextBom.UTF_8, report.detectedBom)
    assertEquals(TextEncodingId("UTF-8"), report.recommended)
    assertFalse(report.requiresUserConfirmation)
  }

  @Test
  fun ambiguousResultsRequireExplicitUserConfirmation() = kotlinx.coroutines.runBlocking {
    val detector = object : EncodingDetectionProvider {
      override val providerId = "test-ambiguous"
      override suspend fun detect(
        input: EncodingDetectionInput,
        registry: TextEncodingRegistry,
      ) = listOf(
        EncodingDetectionCandidate(
          TextEncodingId("UTF-8"), 0.72,
          setOf(EncodingDetectionEvidence.VALID_BYTE_SEQUENCE),
        ),
        EncodingDetectionCandidate(
          TextEncodingId("windows-1252"), 0.68,
          setOf(EncodingDetectionEvidence.STATISTICAL_MODEL),
        ),
      )
    }
    val service = CompositeTextEncodingDetectionService(registry, listOf(detector))
    val report = service.detect(EncodingDetectionInput(byteArrayOf(0x41), 1, true))
    assertNull(report.recommended)
    assertTrue(report.requiresUserConfirmation)
    assertEquals(2, report.candidates.size)
  }

  @Test
  fun documentEncodingTracksDifferentSourceAndOutputCharsets() {
    val state = DocumentEncodingState(
      sourceEncoding = TextEncodingId("windows-1252"),
      outputEncoding = TextEncodingId("UTF-8"),
      sourceBom = TextBom.NONE,
      outputBom = TextBom.UTF_8,
    )
    assertTrue(state.requiresTranscoding)
  }
}
