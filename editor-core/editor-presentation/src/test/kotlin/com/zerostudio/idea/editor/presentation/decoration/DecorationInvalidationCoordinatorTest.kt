package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecorationInvalidationCoordinatorTest {
  private val id = DocumentId("doc")
  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))

  @Test fun advancesVersionAndRebasesUntouchedDecorations() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, listOf(
      EditorDecoration("later", DecorationKind.SEMANTIC, range(20, 25), DocumentVersion(1)))))
    assertTrue(DecorationInvalidationCoordinator(store).onDocumentEdited(
      DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2),
        listOf(DecorationEditMapping(range(10, 12), range(10, 15))))))
    val snapshot = store.snapshot(id)!!
    assertEquals(DocumentVersion(2), snapshot.documentVersion)
    assertEquals(range(23, 28), snapshot.decorations.single().decoration.range)
  }

  @Test fun staleEventCannotAdvanceStore() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(2), "syntax", 0, emptyList()))
    assertFalse(DecorationInvalidationCoordinator(store).onDocumentEdited(
      DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2), emptyList())))
    assertEquals(DocumentVersion(2), store.snapshot(id)!!.documentVersion)
  }

  @Test fun removesPartialProviderShardWhoseScopeIsTouched() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, emptyList(), range(0, 10)))
    assertTrue(DecorationInvalidationCoordinator(store).onDocumentEdited(
      DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2),
        listOf(DecorationEditMapping(range(5, 5), range(5, 6))))))
    assertTrue(store.snapshot(id)!!.batches.isEmpty())
  }

  @Test fun sameVersionProviderUpdateFencesAnInFlightRebase() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, emptyList()))
    val captured = store.snapshot(id)!!
    store.replace(DecorationBatch(id, DocumentVersion(1), "lsp", 1, emptyList()))
    assertFalse(store.advanceDocument(id, DocumentVersion(1), captured.generation, DocumentVersion(2), emptyList()))
  }
}
