package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class DecorationMergerTest {
  private fun item(source: String, sourcePriority: Int, priority: Int, label: String) =
    SourcedDecoration(source, sourcePriority, EditorDecoration(
      "same", DecorationKind.DIAGNOSTIC, TextRange(TextOffset(1), TextOffset(4)),
      DocumentVersion(3), priority, label))

  @Test fun deduplicatesWithinSourceAndUsesStablePriorityWinner() {
    val result = DecorationMerger().merge(listOf(
      item("lsp", 10, 2, "low"),
      item("lsp", 10, 5, "high"),
      item("ats", 1, 4, "other-source"),
    ))
    assertEquals(2, result.size)
    assertEquals("high", result.first { it.sourceId == "lsp" }.decoration.label)
  }

  @Test fun ordersByRangeThenDecorationAndSourcePriority() {
    val first = item("first", 1, 1, "first")
    val second = item("second", 2, 3, "second")
    assertEquals("second", DecorationMerger().merge(listOf(first, second)).first().sourceId)
  }
}
