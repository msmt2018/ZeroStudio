package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.*
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import com.zerostudio.idea.editor.document.io.api.DocumentInputHandle
import com.zerostudio.idea.editor.document.io.provider.InMemoryDocumentProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.URI

class EncodingProbeTest {
  @Test fun detectsBomAndRestoresSampleBytesForDecoder() = runBlocking {
    val registry = CompositeTextEncodingRegistry()
    val service = CompositeTextEncodingDetectionService(registry, listOf(BomEncodingDetectionProvider()))
    val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65)
    val handle = DocumentInputHandle(
      ByteArrayInputStream(bytes),
      DocumentResourceMetadata(URI("memory:bom"), byteLength = bytes.size.toLong()),
    )
    val result = EncodingProbe(service).probe(handle)
    assertEquals(com.zerostudio.idea.editor.api.model.TextBom.UTF_8, result.report.detectedBom)
    assertTrue(result.input.readBytes().contentEquals(bytes))
    handle.close()
  }

  @Test fun doesNotTreatAsciiAsProofOfUtf8() = runBlocking {
    val registry = CompositeTextEncodingRegistry()
    val service = CompositeTextEncodingDetectionService(registry, listOf(StrictUtf8EncodingDetectionProvider()))
    val bytes = "plain ascii".toByteArray()
    val handle = DocumentInputHandle(ByteArrayInputStream(bytes), DocumentResourceMetadata(URI("memory:ascii"), byteLength = bytes.size.toLong()))
    val report = EncodingProbe(service).probe(handle).report
    assertTrue(report.candidates.isEmpty())
    handle.close()
  }
}