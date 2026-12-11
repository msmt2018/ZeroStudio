package com.zerostudio.idea.editor.api.encoding

import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
  fun descriptorUsesRealCharsetEncoderMetrics() {
    val descriptor = (registry.resolve("UTF-8") as TextEncodingResolution.Found).descriptor
    val encoder = registry.charset(descriptor.id)!!.newEncoder()
    assertEquals(encoder.averageBytesPerChar(), descriptor.averageBytesPerCharacter, 0f)
    assertEquals(encoder.maxBytesPerChar(), descriptor.maximumBytesPerCharacter, 0f)
  }

  @Test
  fun descriptorSnapshotsAliasesAndPreservesValueSemantics() {
    val aliases = linkedSetOf("utf8", "unicode-1-1-utf-8")
    val descriptor = TextEncodingDescriptor(
      id = TextEncodingId("UTF-8"),
      displayName = "UTF-8",
      aliases = aliases,
      family = TextEncodingFamily.UNICODE,
      averageBytesPerCharacter = 1f,
      maximumBytesPerCharacter = 3f,
      isUnicode = true,
    )
    aliases.clear()

    assertEquals(setOf("utf8", "unicode-1-1-utf-8"), descriptor.aliases)
    assertEquals(descriptor, descriptor.copy())
    assertEquals(descriptor.hashCode(), descriptor.copy().hashCode())
    val (id, name, copiedAliases) = descriptor
    assertEquals(descriptor.id, id)
    assertEquals(descriptor.displayName, name)
    assertEquals(descriptor.aliases, copiedAliases)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (descriptor.aliases as MutableSet<String>).clear()
    }
  }

  @Test
  fun registryCollectionsCannotMutatePublishedCharsetMetadata() {
    val all = registry.all()
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (all as MutableList<TextEncodingDescriptor>).clear()
    }

    val alias = (registry.resolve("UTF-8") as TextEncodingResolution.Found).descriptor.aliases
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (alias as MutableSet<String>).clear()
    }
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
  fun asciiWithoutEvidenceDoesNotForceAnEncodingChoice() = kotlinx.coroutines.runBlocking {
    val service = CompositeTextEncodingDetectionService(
      registry,
      listOf(BomEncodingDetectionProvider()),
    )
    val report = service.detect(EncodingDetectionInput("plain ascii".toByteArray(), 11, true))
    assertTrue(report.candidates.isEmpty())
    assertNull(report.recommended)
    assertTrue(report.requiresUserConfirmation)
  }

  @Test
  fun strictUtf8DetectorReportsValidNonAsciiWithoutOverclaimingCertainty() = kotlinx.coroutines.runBlocking {
    val service = CompositeTextEncodingDetectionService(
      registry,
      listOf(StrictUtf8EncodingDetectionProvider()),
    )
    val report = service.detect(EncodingDetectionInput("café".toByteArray(Charsets.UTF_8), 5, true))
    assertEquals(TextEncodingId("UTF-8"), report.candidates.single().encoding)
    assertTrue(report.candidates.single().isLosslessForSample == true)
    assertNull(report.recommended)
    assertTrue(report.requiresUserConfirmation)
  }

  @Test
  fun bomDetectionReportsKnownButUnavailableCodecWithoutSelectingIt() = kotlinx.coroutines.runBlocking {
    val utf8Only = object : TextEncodingProvider {
      override val providerId = "utf8-only"
      override fun charsets() = listOf(java.nio.charset.StandardCharsets.UTF_8)
    }
    val limitedRegistry = CompositeTextEncodingRegistry(listOf(utf8Only))
    val service = CompositeTextEncodingDetectionService(
      limitedRegistry,
      listOf(BomEncodingDetectionProvider()),
    )
    val bytes = byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte(), 0x00)
    val report = service.detect(EncodingDetectionInput(bytes, bytes.size.toLong(), true))
    assertEquals(TextBom.UTF_32_BE, report.detectedBom)
    assertTrue(report.candidates.single().isSupported.not())
    assertNull(report.recommended)
    assertTrue(report.requiresUserConfirmation)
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
