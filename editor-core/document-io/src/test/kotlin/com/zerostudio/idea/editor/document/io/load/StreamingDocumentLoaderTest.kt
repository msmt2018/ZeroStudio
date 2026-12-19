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
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.URI
import java.nio.charset.MalformedInputException

class StreamingDocumentLoaderTest {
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