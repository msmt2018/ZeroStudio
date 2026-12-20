package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.*
import com.zerostudio.idea.editor.api.encoding.*
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import com.zerostudio.idea.editor.document.io.encoding.*
import com.zerostudio.idea.editor.document.io.load.*
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DocumentReloadCoordinatorTest {
  @Test fun opensReplacementOnlyForCleanDocument() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:reload")
    provider.put(uri, "external".toByteArray())
    val registry = CompositeTextEncodingRegistry()
    val store = DocumentIoMetadataStore()
    val router = DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider)))
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { DocumentSaveHandler { SaveResult.Saved(it.version) } },
      metadataStore = store,
    )
    val detector = CompositeTextEncodingDetectionService(
      registry, listOf(BomEncodingDetectionProvider(), StrictUtf8EncodingDetectionProvider()),
    )
    val opener = DocumentOpenCoordinator(router, EncodingProbe(detector), EncodingSelectionPolicy(registry), loader)
    val target = TestDocumentFactory.create("reload-target")
    val resource = provider.metadata(DocumentSource(uri))
    store.put(target.id, DocumentInitialMetadata(resource, target.metadata.textEncoding, TextBom.NONE))
    var sawReplacement = false
    val coordinator = DocumentReloadCoordinator(opener, store) { _, replacement ->
      val snapshot = replacement.snapshot()
      try {
        sawReplacement = snapshot.read(com.zerostudio.idea.editor.api.model.TextRange(
          com.zerostudio.idea.editor.api.model.TextOffset(0),
          com.zerostudio.idea.editor.api.model.TextOffset(snapshot.byteLength),
        )).text == "external"
      } finally { snapshot.close() }
      DocumentReloadResult.Reloaded(target.version)
    }
    assertTrue(coordinator.reload(target) is DocumentReloadResult.Reloaded)
    assertTrue(sawReplacement)
    target.close()
  }
}