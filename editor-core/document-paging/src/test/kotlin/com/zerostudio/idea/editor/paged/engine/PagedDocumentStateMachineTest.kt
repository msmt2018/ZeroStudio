package com.zerostudio.idea.editor.paged.engine

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class PagedDocumentStateMachineTest {

  @Test
  fun attachAndWindowReadRequireMatchingGenerationAndVersion() {
    val machine = PagedDocumentStateMachine()
    val documentId = DocumentId("paged-state")
    val attaching = machine.beginAttach(documentId)

    assertTrue(machine.completeAttach(attaching.generation, DocumentVersion(3L), 100L, 8L))
    val requested = TextRange(TextOffset(10L), TextOffset(40L))
    val loading = machine.beginWindowRead(attaching.generation, requested)
    assertNotNull(loading)

    assertTrue(
      machine.completeWindowRead(
        generation = attaching.generation,
        resultVersion = DocumentVersion(3L),
        actualRange = requested,
        isComplete = true,
      ),
    )
    val ready = machine.state() as PagedDocumentEngineState.Ready
    assertEquals(requested, ready.visibleRange)
    assertEquals(true, ready.visibleRangeComplete)
    assertEquals(100L, ready.byteLength)
    assertEquals(8L, ready.lineCount)
  }

  @Test
  fun reattachFencesLateCompletionFromPreviousDocumentGeneration() {
    val machine = PagedDocumentStateMachine()
    val first = machine.beginAttach(DocumentId("first"))
    val second = machine.beginAttach(DocumentId("second"))

    assertFalse(machine.completeAttach(first.generation, DocumentVersion(1L), 10L, 1L))
    assertTrue(machine.completeAttach(second.generation, DocumentVersion(2L), 20L, 2L))
    assertEquals(DocumentId("second"), (machine.state() as PagedDocumentEngineState.Ready).documentId)
  }

  @Test
  fun documentChangeInvalidatesVisibleWindowAndRequiresNewVersion() {
    val machine = PagedDocumentStateMachine()
    val id = DocumentId("versioned")
    val attach = machine.beginAttach(id)
    machine.completeAttach(attach.generation, DocumentVersion(4L), 80L, 5L)
    val range = TextRange(TextOffset(0L), TextOffset(20L))
    machine.beginWindowRead(attach.generation, range)
    machine.completeWindowRead(attach.generation, DocumentVersion(4L), range, true)

    assertFalse(machine.documentChanged(id, DocumentVersion(4L)))
    assertTrue(machine.documentChanged(id, DocumentVersion(5L)))
    val stale = machine.state() as PagedDocumentEngineState.Stale
    assertEquals(DocumentVersion(4L), stale.previousVersion)
    assertEquals(DocumentVersion(5L), stale.currentVersion)
    assertEquals(range, stale.invalidatedRange)
  }

  @Test
  fun partialWindowMustMakeForwardProgressAndMatchCompleteness() {
    val machine = PagedDocumentStateMachine()
    val attach = machine.beginAttach(DocumentId("partial"))
    machine.completeAttach(attach.generation, DocumentVersion(1L), 100L, 1L)
    val request = TextRange(TextOffset(10L), TextOffset(50L))
    machine.beginWindowRead(attach.generation, request)

    assertThrows(IllegalArgumentException::class.java) {
      machine.completeWindowRead(
        attach.generation,
        DocumentVersion(1L),
        TextRange(TextOffset(10L), TextOffset(10L)),
        false,
      )
    }
  }

  @Test
  fun closeIsTerminalAndDetachAdvancesGeneration() {
    val machine = PagedDocumentStateMachine()
    val first = machine.beginAttach(DocumentId("close"))
    val detached = machine.detach()
    assertTrue(detached.generation > first.generation)
    val closed = machine.close()
    assertTrue(machine.state() is PagedDocumentEngineState.Closed)
    assertEquals(closed, machine.close())
    assertThrowsClosed { machine.beginAttach(DocumentId("after-close")) }
  }

  @Test
  fun partialWindowIsAcceptedAsContiguousPrefix() {
    val machine = PagedDocumentStateMachine()
    val attaching = machine.beginAttach(DocumentId("partial-prefix"))
    assertTrue(machine.completeAttach(attaching.generation, DocumentVersion(2L), 100L, 6L))
    val requested = TextRange(TextOffset(5L), TextOffset(45L))
    machine.beginWindowRead(attaching.generation, requested)

    val actual = TextRange(TextOffset(5L), TextOffset(25L))
    assertTrue(
      machine.completeWindowRead(
        attaching.generation,
        DocumentVersion(2L),
        actual,
        isComplete = false,
      ),
    )
    val ready = machine.state() as PagedDocumentEngineState.Ready
    assertEquals(actual, ready.visibleRange)
    assertEquals(false, ready.visibleRangeComplete)
    assertEquals(100L, ready.byteLength)
    assertEquals(6L, ready.lineCount)
  }

  @Test
  fun editDuringWindowReadRejectsLateCompletion() {
    val machine = PagedDocumentStateMachine()
    val attaching = machine.beginAttach(DocumentId("edit-during-read"))
    machine.completeAttach(attaching.generation, DocumentVersion(10L), 100L, 10L)
    val requested = TextRange(TextOffset(20L), TextOffset(40L))
    machine.beginWindowRead(attaching.generation, requested)

    assertTrue(machine.documentChanged(DocumentId("edit-during-read"), DocumentVersion(11L)))
    assertFalse(
      machine.completeWindowRead(
        attaching.generation,
        DocumentVersion(10L),
        requested,
        isComplete = true,
      ),
    )
    val stale = machine.state() as PagedDocumentEngineState.Stale
    assertEquals(DocumentVersion(11L), stale.currentVersion)
  }

  @Test
  fun emptyWindowRequestIsAllowedOnlyForEmptyDocument() {
    val nonEmpty = PagedDocumentStateMachine()
    val nonEmptyAttach = nonEmpty.beginAttach(DocumentId("non-empty-window"))
    nonEmpty.completeAttach(nonEmptyAttach.generation, DocumentVersion(1L), 10L, 1L)
    assertThrows(IllegalArgumentException::class.java) {
      nonEmpty.beginWindowRead(
        nonEmptyAttach.generation,
        TextRange(TextOffset(4L), TextOffset(4L)),
      )
    }

    val empty = PagedDocumentStateMachine()
    val emptyAttach = empty.beginAttach(DocumentId("empty-document"))
    empty.completeAttach(emptyAttach.generation, DocumentVersion(1L), 0L, 1L)
    val emptyRange = TextRange(TextOffset(0L), TextOffset(0L))
    empty.beginWindowRead(emptyAttach.generation, emptyRange)
    assertTrue(
      empty.completeWindowRead(
        emptyAttach.generation,
        DocumentVersion(1L),
        emptyRange,
        isComplete = true,
      ),
    )
    val ready = empty.state() as PagedDocumentEngineState.Ready
    assertEquals(emptyRange, ready.visibleRange)
    assertEquals(true, ready.visibleRangeComplete)
  }

  private fun assertThrowsClosed(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected closed engine to reject transition")
    } catch (_: IllegalStateException) {
      // Expected.
    }
  }
}
