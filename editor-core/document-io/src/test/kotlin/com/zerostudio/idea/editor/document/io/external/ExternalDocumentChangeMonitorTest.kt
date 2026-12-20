package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.net.URI

class ExternalDocumentChangeMonitorTest {
  @Test fun reportsProviderRevisionChange() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:external")
    provider.put(uri, "old".toByteArray())
    val source = DocumentSource(uri)
    val initial = provider.metadata(source)
    val store = DocumentIoMetadataStore()
    val document = TestDocumentFactory.create("external-document")
    store.put(document.id, DocumentInitialMetadata(initial, document.metadata.textEncoding, com.zerostudio.idea.editor.api.model.TextBom.NONE))
    val monitor = ExternalDocumentChangeMonitor(
      DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider))),
      store,
      ExternalChangeDebouncer(0),
    )
    assertEquals(null, monitor.check(document))
    provider.put(uri, "new-content".toByteArray())
    assertNotNull(monitor.check(document))
    document.close()
  }
}