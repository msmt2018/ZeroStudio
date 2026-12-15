package com.zerostudio.idea.editor.presentation.decoration

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Test

class VisibleDecorationQueryTest {
  private fun item(id: String, start: Long, end: Long, version: Long = 1) =
    SourcedDecoration("test", 0, EditorDecoration(id, DecorationKind.SEARCH_MATCH,
      TextRange(TextOffset(start), TextOffset(end)), DocumentVersion(version)))

  @Test fun queriesOverlappingRangesAndExcludesStaleVersions() {
    val index = VisibleDecorationQuery(
      listOf(item("long", 0, 100), item("inside", 20, 30), item("stale", 21, 25, 0)),
      DocumentVersion(1))
    assertEquals(setOf("long", "inside"), index.query(TextRange(TextOffset(22), TextOffset(24)))
      .map { it.decoration.id }.toSet())
  }

  @Test fun excludesHalfOpenEndAndHonorsResultLimit() {
    val index = VisibleDecorationQuery(listOf(item("at-end", 20, 21), item("one", 10, 15), item("two", 12, 18)),
      DocumentVersion(1))
    val result = index.query(TextRange(TextOffset(10), TextOffset(20)), limit = 1)
    assertEquals(1, result.size)
    assertEquals("one", result.single().decoration.id)
  }

  @Test fun emptyQueryHasNoVisibleDecorations() {
    val index = VisibleDecorationQuery(listOf(item("one", 0, 1)), DocumentVersion(1))
    assertEquals(emptyList<SourcedDecoration>(), index.query(TextRange(TextOffset(2), TextOffset(2))))
  }
}
