package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingRegistry
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DocumentSaveCoordinatorTest {
  @Test fun rejectsExternalRevisionConflictWithoutOverwriting() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:conflict")
    provider.put(uri, "original".toByteArray())
    val source = DocumentSource(uri)
    val store = DocumentIoMetadataStore()
    val document = TestDocumentFactory.create("save-conflict", "local")
    store.put(document.id, DocumentInitialMetadata(provider.metadata(source), document.metadata.textEncoding, com.zerostudio.idea.editor.api.model.TextBom.NONE))
    provider.put(uri, "external".toByteArray())
    val coordinator = DocumentSaveCoordinator(
      DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider))),
      CompositeTextEncodingRegistry(),
      store,
    )
    val snapshot = document.snapshot()
    try {
      val result = coordinator.saveSnapshot(snapshot, store.get(document.id)!!)
      assertTrue(result is com.zerostudio.idea.editor.api.document.SaveResult.Conflict)
      assertTrue(provider.bytes(uri)!!.contentEquals("external".toByteArray()))
    } finally {
      snapshot.close()
      document.close()
    }
  }
}