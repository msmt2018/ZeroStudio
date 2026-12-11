package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentFragmentContractTest {
  private val documentId = DocumentId("doc")
  private val version = DocumentVersion(3)

  @Test
  fun fragmentRejectsEmptyPayloadRange() {
    assertThrows(IllegalArgumentException::class.java) { fragment(0, 0, "") }
  }

  @Test
  fun nonEmptyWindowMustMakeForwardProgress() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(documentId, version, range(0, 4), emptyList(), isComplete = false)
    }
  }

  @Test
  fun incompleteWindowMustStopBeforeRequestedEnd() {
    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(
        documentId, version, range(0, 4), listOf(fragment(0, 4, "abcd")), isComplete = false,
      )
    }
  }

  @Test
  fun completeWindowMustCoverRequestedRangeExactly() {
    val window = DocumentFragmentWindow(
      documentId,
      version,
      range(0, 4),
      listOf(fragment(0, 2, "ab", 0), fragment(2, 4, "cd", 1)),
      isComplete = true,
    )
    assertEquals(2, window.fragments.size)
  }

  @Test
  fun fragmentCollectionIsDefensivelyCopiedAndUnmodifiable() {
    val first = fragment(0, 2, "ab")
    val source = mutableListOf(first)
    val window = DocumentFragmentWindow(
      documentId, version, range(0, 4), source, isComplete = false,
    )

    source.clear()
    assertEquals(listOf(first), window.fragments)
    assertThrows(UnsupportedOperationException::class.java) {
      (window.fragments as MutableList<DocumentFragment>).clear()
    }
  }

  @Test
  fun emptyRequestMustBeCompleteAndContainNoFragments() {
    val window = DocumentFragmentWindow(
      documentId, version, range(5, 5), emptyList(), isComplete = true,
    )
    assertTrue(window.isComplete)
    assertTrue(window.fragments.isEmpty())
  }

  @Test
  fun fragmentsMustMatchDocumentVersionAndContiguousOffsets() {
    val first = fragment(0, 2, "ab")
    val wrongDocument = DocumentFragment(DocumentId("other"), version, 1, range(2, 4), "cd")
    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(
        documentId, version, range(0, 4), listOf(first, wrongDocument), isComplete = true,
      )
    }

    assertThrows(IllegalArgumentException::class.java) {
      DocumentFragmentWindow(
        documentId,
        version,
        range(0, 5),
        listOf(first, fragment(3, 5, "de", 1)),
        isComplete = false,
      )
    }
  }

  private fun fragment(start: Long, end: Long, text: String, page: Long = 0) =
    DocumentFragment(documentId, version, page, range(start, end), text)

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
