package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.DocumentOpenResult
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.encoding.BomEncodingDetectionProvider
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingDetectionService
import com.zerostudio.idea.editor.api.encoding.CompositeTextEncodingRegistry
import com.zerostudio.idea.editor.api.encoding.StrictUtf8EncodingDetectionProvider
import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DocumentOpenCoordinatorTest {
  @Test fun opensStreamingMemoryDocumentIntoPieceTreeOwner() = runBlocking {
    val registry = CompositeTextEncodingRegistry()
    val detector = CompositeTextEncodingDetectionService(
      registry,
      listOf(BomEncodingDetectionProvider(), StrictUtf8EncodingDetectionProvider()),
    )
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:open-test")
    provider.put(uri, "hello\n你好".toByteArray(Charsets.UTF_8))
    val metadataStore = DocumentIoMetadataStore()
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { DocumentSaveHandler { snapshot -> SaveResult.Saved(snapshot.version) } },
      metadataStore = metadataStore,
    )
    val coordinator = DocumentOpenCoordinator(
      router = DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider))),
      probe = EncodingProbe(detector),
      selectionPolicy = EncodingSelectionPolicy(registry),
      loader = loader,
    )
    val result = coordinator.open(DocumentSource(uri))
    assertTrue(result is DocumentOpenResult.Opened)
    val document = (result as DocumentOpenResult.Opened).document
    val snapshot = document.snapshot()
    try {
      assertEquals("hello\n你好", snapshot.read(
        com.zerostudio.idea.editor.api.model.TextRange(
          com.zerostudio.idea.editor.api.model.TextOffset(0),
          com.zerostudio.idea.editor.api.model.TextOffset(snapshot.byteLength),
        ),
      ).text)
      assertTrue(metadataStore.get(document.id) != null)
    } finally {
      snapshot.close()
      document.close()
    }
  }
}