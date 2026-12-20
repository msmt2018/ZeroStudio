package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentOpenOptions
import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.api.model.TextEncodingId
import com.zerostudio.idea.editor.document.io.api.DocumentInputHandle
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.charset.MalformedInputException
import java.security.MessageDigest

class StreamingDocumentLoaderTest {
  @Test
  fun capturesExactSourceFingerprintDuringStreamingDecode() = runBlocking {
    val uri = URI("memory:fingerprint")
    val bytes = "alpha\r\nbeta".toByteArray(Charsets.UTF_8)
    val metadata = DocumentResourceMetadata(uri, byteLength = bytes.size.toLong())
    val handle = DocumentInputHandle(ByteArrayInputStream(bytes), metadata)
    val initial = DocumentInitialMetadata(metadata, DocumentEncodingState(), TextBom.NONE)
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { DocumentSaveHandler { SaveResult.Saved(it.version) } },
    )
    val result = loader.load(
      DocumentLoadPlan(
        source = DocumentSource(uri),
        input = handle,
        charsetId = TextEncodingId("UTF-8"),
        charset = Charsets.UTF_8,
        bom = TextBom.NONE,
        options = DocumentOpenOptions(),
      ),
      initial,
    )
    try {
      val expected = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 0xFF) }
      assertEquals(expected, result.metadata.sourceFingerprintSha256)
      assertEquals(bytes.size.toLong(), result.metadata.sourceFingerprintBytes)
    } finally {
      result.document.close()
    }
  }

  @Test fun strictDecodeFailureClosesInputAndPublishesNoDocument() {
    val uri = URI("memory:invalid-utf8")
    val metadata = DocumentResourceMetadata(uri, byteLength = 2)
    val handle = DocumentInputHandle(ByteArrayInputStream(byteArrayOf(0xC3.toByte(), 0x28)), metadata)
    val initial = DocumentInitialMetadata(metadata, DocumentEncodingState(), TextBom.NONE)
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { DocumentSaveHandler { SaveResult.Saved(it.version) } },
    )
    assertThrows(MalformedInputException::class.java) {
      runBlocking {
        loader.load(
          DocumentLoadPlan(
            source = DocumentSource(uri),
            input = handle,
            charsetId = TextEncodingId("UTF-8"),
            charset = Charsets.UTF_8,
            bom = TextBom.NONE,
            options = DocumentOpenOptions(),
            inputStream = handle.stream,
          ),
          initial,
        )
      }
    }
    assertTrue(handle.isClosed)
  }
}