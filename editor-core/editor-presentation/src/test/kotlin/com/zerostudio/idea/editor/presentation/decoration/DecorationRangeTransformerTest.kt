package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DecorationRangeTransformerTest {
  private val id = DocumentId("doc")
  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))
  private fun batch() = DecorationBatch(id, DocumentVersion(1), "syntax", 0, listOf(
    EditorDecoration("before", DecorationKind.SEMANTIC, range(1, 3), DocumentVersion(1)),
    EditorDecoration("after", DecorationKind.SEMANTIC, range(20, 25), DocumentVersion(1)),
    EditorDecoration("touched", DecorationKind.SEMANTIC, range(8, 12), DocumentVersion(1))))

  @Test fun shiftsOnlyDecorationsAfterCommittedInsertAndDropsTouchedRanges() {
    val edits = DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2),
      listOf(DecorationEditMapping(range(10, 12), range(10, 15))))
    val result = DecorationRangeTransformer().transform(batch(), edits)!!
    assertEquals(range(1, 3), result.decorations.first { it.id == "before" }.range)
    assertEquals(range(23, 28), result.decorations.first { it.id == "after" }.range)
    assertEquals(setOf("before", "after"), result.decorations.map { it.id }.toSet())
    assertEquals(DocumentVersion(2), result.documentVersion)
  }

  @Test fun shiftsLaterDecorationsBackwardAfterDeletion() {
    val edits = DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2),
      listOf(DecorationEditMapping(range(10, 15), range(10, 12))))
    val result = DecorationRangeTransformer().transform(batch(), edits)!!
    assertEquals(range(17, 22), result.decorations.first { it.id == "after" }.range)
  }

  @Test fun rejectsMultipleInsertionsAtOneAmbiguousOffset() {
    try {
      DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2), listOf(
        DecorationEditMapping(range(5, 5), range(5, 6)),
        DecorationEditMapping(range(5, 5), range(6, 7))))
      throw AssertionError("Expected ambiguous insertion mappings to be rejected")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }

  @Test fun invalidatesPartialShardWhenEditTouchesItsComputedScope() {
    val partial = DecorationBatch(id, DocumentVersion(1), "syntax", 0,
      listOf(EditorDecoration("a", DecorationKind.SEMANTIC, range(2, 4), DocumentVersion(1))),
      computedRange = range(0, 10))
    val edit = DecorationEditBatch(id, DocumentVersion(1), DocumentVersion(2),
      listOf(DecorationEditMapping(range(10, 10), range(10, 12))))
    assertNull(DecorationRangeTransformer().transform(partial, edit))
  }

  @Test fun rejectsForeignOrStaleEditBatch() {
    val foreign = DecorationEditBatch(DocumentId("other"), DocumentVersion(1), DocumentVersion(2), emptyList())
    assertNull(DecorationRangeTransformer().transform(batch(), foreign))
  }
}
