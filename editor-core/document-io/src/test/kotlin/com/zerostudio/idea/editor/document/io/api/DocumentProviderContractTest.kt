package com.zerostudio.idea.editor.document.io.api

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.provider.InMemoryDocumentProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DocumentProviderContractTest {
  @Test fun reportsKnownAndUnknownCapabilitiesSeparately() {
    val provider = InMemoryDocumentProvider()
    val capabilities = provider.capabilities(DocumentSource(URI("memory:test")))
    assertEquals(CapabilitySupport.SUPPORTED, capabilities.read)
    assertEquals(CapabilitySupport.SUPPORTED, capabilities.atomicReplace)
    assertEquals(CapabilitySupport.UNKNOWN, DocumentProviderCapabilities().observeChanges)
  }

  @Test fun inputMetadataAndContentShareOneResourceIdentity() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:contract")
    provider.put(uri, byteArrayOf(4, 5, 6))
    val handle = provider.openInput(DocumentSource(uri))
    assertEquals(uri, handle.metadata.uri)
    assertEquals(3L, handle.metadata.byteLength)
    assertTrue(handle.stream.readBytes().contentEquals(byteArrayOf(4, 5, 6)))
    handle.close()
  }
}