package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DecorationStoreTest {
  private val id = DocumentId("doc")
  private fun decoration(name: String, start: Long, end: Long, version: Long = 1) =
    EditorDecoration(name, DecorationKind.DIAGNOSTIC, TextRange(TextOffset(start), TextOffset(end)), DocumentVersion(version))

  @Test fun replacesCompleteSourceAndRetainsOtherProviders() {
    val store = DecorationStore()
    assertEquals(DecorationStoreResult.APPLIED, store.replace(DecorationBatch(id, DocumentVersion(1), "ats", 1, listOf(decoration("a", 0, 2)))))
    store.replace(DecorationBatch(id, DocumentVersion(1), "lsp", 2, listOf(decoration("b", 3, 4))))
    store.replace(DecorationBatch(id, DocumentVersion(1), "ats", 1, listOf(decoration("c", 5, 6))))
    assertEquals(setOf("b", "c"), store.snapshot(id)!!.decorations.map { it.decoration.id }.toSet())
  }

  @Test fun partialShardsAreIndependentlyReplaceableAndScopeModesCannotMix() {
    val store = DecorationStore()
    val first = TextRange(TextOffset(0), TextOffset(10))
    val second = TextRange(TextOffset(10), TextOffset(20))
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, listOf(decoration("a", 1, 2)), first))
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, listOf(decoration("b", 11, 12)), second))
    assertEquals(DecorationStoreResult.SCOPE_CONFLICT, store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, emptyList())))
    assertEquals(2, store.snapshot(id)!!.decorations.size)
  }

  @Test fun overlappingPartialShardsAreRejected() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, emptyList(),
      TextRange(TextOffset(0), TextOffset(10))))
    assertEquals(DecorationStoreResult.SCOPE_CONFLICT, store.replace(DecorationBatch(id, DocumentVersion(1),
      "syntax", 0, emptyList(), TextRange(TextOffset(9), TextOffset(20)))))
  }

  @Test fun staleRevisionCannotReplaceCurrentData() {
    val store = DecorationStore()
    store.replace(DecorationBatch(id, DocumentVersion(2), "syntax", 0, emptyList()))
    assertEquals(DecorationStoreResult.STALE_VERSION, store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, emptyList())))
    assertNotNull(store.snapshot(id))
    assertNull(store.snapshot(DocumentId("other")))
  }

  @Test fun budgetFailureDoesNotAdvanceDocumentVersion() {
    val store = DecorationStore(maxDecorationsPerDocument = 1)
    store.replace(DecorationBatch(id, DocumentVersion(1), "syntax", 0, listOf(decoration("one", 0, 1))))
    val result = store.replace(DecorationBatch(id, DocumentVersion(2), "syntax", 0,
      listOf(decoration("a", 0, 1, 2), decoration("b", 1, 2, 2))))
    assertEquals(DecorationStoreResult.BUDGET_EXCEEDED, result)
    assertEquals(DocumentVersion(1), store.snapshot(id)!!.documentVersion)
  }
}
