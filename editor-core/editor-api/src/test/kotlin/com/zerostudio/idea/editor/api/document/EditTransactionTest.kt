package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNotSame
import org.junit.Test

class EditTransactionTest {
  @Test
  fun sortsEditsIntoDeterministicDocumentOrder() {
    val transaction = EditTransaction(
      expectedVersion = DocumentVersion(3),
      edits = listOf(edit(8, 9), edit(1, 2), edit(4, 5)),
    )
    assertEquals(listOf(1L, 4L, 8L), transaction.edits.map { it.range.start.byteOffset })
  }

  @Test
  fun transactionOwnsImmutableSnapshotsOfBothEditOrders() {
    val source = mutableListOf(edit(8, 9), edit(1, 2))
    val transaction = EditTransaction(DocumentVersion(3), source)

    source.clear()
    assertEquals(listOf(1L, 8L), transaction.edits.map { it.range.start.byteOffset })
    assertEquals(listOf(8L, 1L), transaction.editsInApplicationOrder.map { it.range.start.byteOffset })
    assertNotSame(source, transaction.edits)
    assertThrows(UnsupportedOperationException::class.java) {
      (transaction.edits as MutableList<TextEdit>).clear()
    }
    assertThrows(UnsupportedOperationException::class.java) {
      (transaction.editsInApplicationOrder as MutableList<TextEdit>).clear()
    }
  }

  @Test
  fun rejectsOverlappingRanges() {
    assertThrows(IllegalArgumentException::class.java) {
      EditTransaction(
        DocumentVersion(1),
        listOf(edit(1, 5), edit(4, 8)),
      )
    }
  }

  @Test
  fun rejectsInsertionAtSameStartAsReplacement() {
    assertThrows(IllegalArgumentException::class.java) {
      EditTransaction(
        DocumentVersion(1),
        listOf(edit(3, 3), edit(3, 7)),
      )
    }
  }

  @Test
  fun permitsAdjacentEditsAndInsertionAtPreviousEnd() {
    val transaction = EditTransaction(
      DocumentVersion(1),
      listOf(edit(1, 3), edit(3, 3), edit(4, 5)),
    )
    assertEquals(3, transaction.edits.size)
  }

  private fun edit(start: Long, end: Long) =
    TextEdit(TextRange(TextOffset(start), TextOffset(end)), "x")
}
