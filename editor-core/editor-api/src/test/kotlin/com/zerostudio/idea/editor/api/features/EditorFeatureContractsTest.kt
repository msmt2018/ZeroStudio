package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Test

class EditorFeatureContractsTest {
  @Test
  fun searchMatchSnapshotsCapturesAndPreservesValueSemantics() {
    val captures = mutableListOf(TextRange(TextOffset(2), TextOffset(4)))
    val match = SearchMatch(DocumentId("doc"), DocumentVersion(7), TextRange(TextOffset(1), TextOffset(5)), "abcd", captures)
    captures += TextRange(TextOffset(5), TextOffset(6))

    assertEquals(1, match.captures.size)
    assertNotSame(captures, match.captures)
    assertThrows(UnsupportedOperationException::class.java) {
      (match.captures as MutableList<TextRange>).clear()
    }
    assertEquals(match, match.copy())
    assertEquals(match.hashCode(), match.copy().hashCode())
    assertEquals(match.captures, match.component5())
  }

  @Test
  fun documentDiffSnapshotsHunksAndPreservesValueSemantics() {
    val hunks = mutableListOf(DiffHunk(DiffKind.MODIFY, TextRange(TextOffset(1), TextOffset(2)), TextRange(TextOffset(3), TextOffset(4))))
    val diff = DocumentDiff(DocumentVersion(2), DocumentVersion(3), hunks)
    hunks.clear()

    assertEquals(1, diff.hunks.size)
    assertThrows(UnsupportedOperationException::class.java) {
      (diff.hunks as MutableList<DiffHunk>).add(
        DiffHunk(DiffKind.EQUAL, TextRange(TextOffset(0), TextOffset(0)), TextRange(TextOffset(0), TextOffset(0))),
      )
    }
    assertEquals(diff, diff.copy())
    assertEquals(diff.hashCode(), diff.copy().hashCode())
    assertEquals(diff.hunks, diff.component3())
  }

  @Test
  fun decorationSnapshotsMetadataAndValidatesStableIdentity() {
    val metadata = linkedMapOf("source" to "lsp")
    val decoration = EditorDecoration("diag-1", DecorationKind.DIAGNOSTIC, TextRange(TextOffset(0), TextOffset(2)), DocumentVersion(4), metadata = metadata)
    metadata["source"] = "mutated"
    metadata["extra"] = "value"

    assertEquals(mapOf("source" to "lsp"), decoration.metadata)
    assertThrows(UnsupportedOperationException::class.java) {
      (decoration.metadata as MutableMap<String, String>)["source"] = "changed"
    }
    assertEquals(decoration, decoration.copy())
    assertEquals(decoration.hashCode(), decoration.copy().hashCode())
    assertThrows(IllegalArgumentException::class.java) {
      EditorDecoration(" ", DecorationKind.CUSTOM, TextRange(TextOffset(0), TextOffset(0)), DocumentVersion(0))
    }
    assertThrows(IllegalArgumentException::class.java) {
      EditorDecoration("valid", DecorationKind.CUSTOM, TextRange(TextOffset(0), TextOffset(0)), DocumentVersion(0), metadata = mapOf("" to "value"))
    }
  }

  @Test
  fun foldRegionRejectsBlankIdentityAndEmptyPlaceholder() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("", TextRange(TextOffset(0), TextOffset(1)))
    }
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("fold-1", TextRange(TextOffset(0), TextOffset(1)), placeholder = "")
    }
    assertThrows(IllegalArgumentException::class.java) {
      FoldRegion("fold-1", TextRange(TextOffset(0), TextOffset(1)), kind = " ")
    }
  }
}
