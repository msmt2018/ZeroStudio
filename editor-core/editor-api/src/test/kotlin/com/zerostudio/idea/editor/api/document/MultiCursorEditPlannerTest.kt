package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiCursorEditPlannerTest {

  @Test
  fun createsOneVersionBoundTransactionAndExposesDescendingApplicationOrder() {
    val first = cursor("first", 2, 4)
    val second = cursor("second", 12, 12)
    val third = cursor("third", 7, 9)
    val cursors = EditorCursorSet(listOf(second, first, third), second.id)

    val plan = MultiCursorEditPlanner.replaceAll(
      cursors = cursors,
      expectedVersion = DocumentVersion(41),
      replacement = "x",
    )

    assertEquals(cursors, plan.sourceCursors)
    assertEquals(DocumentVersion(41), plan.expectedVersion)
    assertEquals(3, plan.effectiveCursors.size)
    assertEquals(
      listOf(2L, 7L, 12L),
      plan.transaction.edits.map { it.range.start.byteOffset },
    )
    assertEquals(
      listOf(12L, 7L, 2L),
      plan.transaction.editsInApplicationOrder.map { it.range.start.byteOffset },
    )
    assertTrue(plan.transaction.edits.all { it.replacement == "x" })
    assertEquals(EditOrigin.USER, plan.transaction.origin)
  }

  @Test
  fun coalescesOverlappingSelectionsAndDuplicateCaretsBeforePlanning() {
    val primary = EditorCursor(
      id = EditorCursorId("primary"),
      anchor = TextOffset(15),
      active = TextOffset(10),
    )
    val overlap = cursor("overlap", 12, 18)
    val duplicateCaret = cursor("caret-a", 30, 30)
    val duplicateCaret2 = cursor("caret-b", 30, 30)
    val source = EditorCursorSet(
      listOf(overlap, duplicateCaret, primary, duplicateCaret2),
      primary.id,
    )

    val plan = MultiCursorEditPlanner.replaceAll(
      source,
      DocumentVersion(9),
      replacement = "",
    )

    assertEquals(2, plan.effectiveCursors.size)
    assertEquals(2, plan.transaction.edits.size)
    val merged = plan.effectiveCursors[plan.effectiveCursors.primaryCursorId]!!
    assertEquals(TextOffset(18), merged.anchor)
    assertEquals(TextOffset(10), merged.active)
    assertTrue(merged.isReversed)
    assertEquals(primary.id, merged.id)
  }

  @Test
  fun keepsAdjacentNonEmptySelectionsAsSeparateEdits() {
    val cursors = EditorCursorSet(
      listOf(cursor("left", 0, 4), cursor("right", 4, 8)),
      EditorCursorId("left"),
    )

    val plan = MultiCursorEditPlanner.replaceAll(
      cursors,
      DocumentVersion(3),
      replacement = "!",
    )

    assertEquals(2, plan.effectiveCursors.size)
    assertEquals(2, plan.transaction.edits.size)
    assertEquals(4L, plan.transaction.edits[0].range.end.byteOffset)
    assertEquals(4L, plan.transaction.edits[1].range.start.byteOffset)
  }

  @Test
  fun computesPerCursorReplacementOnceInDocumentOrder() {
    val cursors = EditorCursorSet(
      listOf(cursor("late", 20, 20), cursor("early", 2, 2)),
      EditorCursorId("late"),
    )
    val visited = ArrayList<String>()

    val plan = MultiCursorEditPlanner.plan(
      cursors = cursors,
      expectedVersion = DocumentVersion(5),
      replacementFor = { cursor ->
        visited += cursor.id.value
        cursor.id.value
      },
    )

    assertEquals(listOf("early", "late"), visited)
    assertEquals(listOf("early", "late"), plan.transaction.edits.map { it.replacement })
    assertFalse(plan.transaction.editsInApplicationOrder.first().range.start.byteOffset <
      plan.transaction.editsInApplicationOrder.last().range.start.byteOffset)
  }

  private fun cursor(id: String, anchor: Long, active: Long): EditorCursor = EditorCursor(
    id = EditorCursorId(id),
    anchor = TextOffset(anchor),
    active = TextOffset(active),
  )
}
