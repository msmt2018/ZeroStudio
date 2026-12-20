package com.zerostudio.idea.editor.document.io.metadata

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import com.zerostudio.idea.editor.api.model.DocumentEncodingState
import com.zerostudio.idea.editor.api.model.TextBom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URI

class DocumentIoMetadataStoreTest {
  @Test fun boundsEntriesAndEvictsLeastRecentlyUsedMetadata() {
    val store = DocumentIoMetadataStore(maximumEntries = 2)
    val first = DocumentId("first")
    val second = DocumentId("second")
    val third = DocumentId("third")
    store.put(first, metadata("memory:first"))
    store.put(second, metadata("memory:second"))
    store.get(first)
    store.put(third, metadata("memory:third"))
    assertEquals("memory:first", store.get(first)?.resource?.uri.toString())
    assertNull(store.get(second))
    assertEquals(2, store.size())
  }

  private fun metadata(uri: String) = DocumentInitialMetadata(
    DocumentResourceMetadata(URI(uri)), DocumentEncodingState(), TextBom.NONE,
  )
}