package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.encoding.*
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class EncodingChangeCoordinatorTest {
  @Test fun previewCountsReplacementCharactersBeforeApply() = runBlocking {
    val document = TestDocumentFactory.create("encoding-change", "你好")
    val store = DocumentIoMetadataStore()
    store.put(
      document.id,
      DocumentInitialMetadata(
        DocumentResourceMetadata(URI("memory:encoding")),
        document.metadata.textEncoding,
        TextBom.NONE,
      ),
    )
    val registry = CompositeTextEncodingRegistry()
    val controller = EncodingChangeCoordinator({ id -> if (id == document.id) document else null }, registry, store)
    val request = EncodingChangeRequest(
      expectedVersion = document.version,
      targetEncoding = TextEncodingId("windows-1252"),
      mode = EncodingChangeMode.CHANGE_OUTPUT_ENCODING,
      unmappableCharacterPolicy = UnmappableCharacterPolicy.REPLACE,
      bomPolicy = EncodingBomPolicy.REMOVE,
    )
    val preview = controller.preview(document.id, request)
    assertTrue(preview.canApply)
    assertEquals(2L, preview.unmappableCodePointCount)
    assertFalse(preview.preservesUnicodeText)
    assertTrue(EncodingChangeWarning.REPLACEMENT_CHARACTERS_REQUIRED in preview.warnings)
    val applied = controller.apply(document.id, request)
    assertTrue(applied is EncodingChangeResult.Applied)
    document.close()
  }
}