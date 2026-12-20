package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.api.document.*
import com.zerostudio.idea.editor.api.encoding.*
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.encoding.EncodingProbe
import com.zerostudio.idea.editor.document.io.encoding.EncodingSelectionPolicy
import com.zerostudio.idea.editor.document.io.load.*
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.provider.*
import com.zerostudio.idea.editor.document.io.save.DocumentSaveCoordinator
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class DocumentIoLifecycleIntegrationTest {
  @Test fun opensEditsAndSavesExactSnapshotThroughProvider() = runBlocking {
    val registry = CompositeTextEncodingRegistry()
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:lifecycle")
    provider.put(uri, "abc".toByteArray())
    val router = DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider)))
    val metadataStore = DocumentIoMetadataStore()
    lateinit var saves: DocumentSaveCoordinator
    val loader = StreamingDocumentLoader(
      saveHandlerFactory = { initial -> saves.saveHandler(initial) },
      metadataStore = metadataStore,
    )
    saves = DocumentSaveCoordinator(router, registry, metadataStore)
    val detector = CompositeTextEncodingDetectionService(
      registry, listOf(BomEncodingDetectionProvider(), StrictUtf8EncodingDetectionProvider()),
    )
    val opener = DocumentOpenCoordinator(
      router, EncodingProbe(detector), EncodingSelectionPolicy(registry), loader,
    )
    val opened = opener.open(DocumentSource(uri)) as DocumentOpenResult.Opened
    val document = opened.document
    try {
      val edit = document.apply(
        EditTransaction(
          expectedVersion = DocumentVersion(0),
          edits = listOf(TextEdit(TextRange(TextOffset(0), TextOffset(3)), "xyz")),
        ),
      )
      assertTrue(edit is EditApplyResult.Applied)
      assertTrue(document.isDirty)
      assertTrue(document.save() is SaveResult.Saved)
      assertTrue(!document.isDirty)
      assertArrayEquals("xyz".toByteArray(), provider.bytes(uri))
    } finally {
      document.close()
    }
  }
}