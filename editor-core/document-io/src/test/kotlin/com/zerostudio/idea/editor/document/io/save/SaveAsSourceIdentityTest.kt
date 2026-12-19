package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingRegistry
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.net.URI

class SaveAsSourceIdentityTest {
  @Test fun changesSourceIdentityOnlyAfterDestinationCommit() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val original = URI("memory:original")
    val destination = URI("memory:destination")
    provider.put(original, "content".toByteArray())
    val store = DocumentIoMetadataStore()
    val resource = provider.metadata(DocumentSource(original))
    val document = TestDocumentFactory.create("save-as", "content")
    store.put(document.id, DocumentInitialMetadata(resource, document.metadata.textEncoding, com.zerostudio.idea.editor.api.model.TextBom.NONE))
    val coordinator = DocumentSaveCoordinator(
      DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider))),
      CompositeTextEncodingRegistry(),
      store,
    )
    val result = coordinator.saveAs(document, DocumentSource(destination))
    assertTrueSaved(result)
    assertEquals(destination, store.get(document.id)?.resource?.uri)
    assertArrayEquals("content".toByteArray(), provider.bytes(destination))
    document.close()
  }

  private fun assertTrueSaved(result: com.zerostudio.idea.editor.api.document.SaveResult) {
    org.junit.Assert.assertTrue(result is com.zerostudio.idea.editor.api.document.SaveResult.Saved)
  }
}