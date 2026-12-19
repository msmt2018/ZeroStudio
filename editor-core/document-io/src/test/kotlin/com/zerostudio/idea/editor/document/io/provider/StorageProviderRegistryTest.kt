package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.net.URI

class StorageProviderRegistryTest {
  @Test fun routesMemorySource() {
    val provider = InMemoryDocumentProvider()
    val router = DefaultDocumentProviderRouter(StorageProviderRegistry(listOf(provider)))
    assertEquals(provider, router.resolve(DocumentSource(URI("memory:item"))))
  }

  @Test fun rejectsDuplicateProviderIds() {
    assertThrows(IllegalArgumentException::class.java) {
      StorageProviderRegistry(listOf(InMemoryDocumentProvider(), InMemoryDocumentProvider()))
    }
  }

  @Test fun distinguishesUnsupportedSource() {
    val router = DefaultDocumentProviderRouter(StorageProviderRegistry())
    assertThrows(DocumentIoFailure.UnsupportedProvider::class.java) {
      router.resolve(DocumentSource(URI("unknown:item")))
    }
  }
}