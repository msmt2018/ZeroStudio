package com.zerostudio.idea.editor.paged.engine

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

  private fun assertThrowsClosed(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected closed engine to reject transition")
    } catch (_: IllegalStateException) {
      // Expected.
    }
  }
}
