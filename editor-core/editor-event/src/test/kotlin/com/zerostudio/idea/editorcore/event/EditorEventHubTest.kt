package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEventHubTest {

  private val documentId = DocumentId("document:test")

  @Test
  fun publishCreatesMonotonicVersionBoundEnvelopes() = runBlocking {
    var now = 100L
    val hub = EditorEventHub(clockEpochMillis = { now++ })
    val first = async(start = CoroutineStart.UNDISPATCHED) { hub.events.first() }

    assertTrue(hub.publish(documentChanged(version = 1L)))
    val envelope = first.await()
    assertEquals(1L, envelope.sequence)
    assertEquals(100L, envelope.publishedAtEpochMillis)
    assertEquals(DocumentVersion(1L), envelope.event.documentVersion)

    val second = async(start = CoroutineStart.UNDISPATCHED) { hub.events.first() }
    assertTrue(hub.publish(documentChanged(version = 2L)))
    assertEquals(2L, second.await().sequence)
    hub.close()
  }

  @Test
  fun documentScopedFlowExcludesOtherDocuments() = runBlocking {
    val hub = EditorEventHub()
    val otherDocument = DocumentId("document:other")
    val scoped = async(start = CoroutineStart.UNDISPATCHED) {
      hub.eventsFor(documentId).first()
    }

    assertTrue(hub.publish(EditorDomainEvent.DocumentChanged(
      documentId = otherDocument,
      documentVersion = DocumentVersion(1L),
      changedRanges = listOf(TextRange(TextOffset(0L), TextOffset(1L))),
    )))
    assertTrue(hub.publish(documentChanged(version = 3L)))
    assertEquals(documentId, scoped.await().event.documentId)
    hub.close()
  }

  @Test
  fun closeRejectsSubsequentPublication() = runBlocking {
    val hub = EditorEventHub()
    hub.close()
    assertFalse(hub.tryPublish(documentChanged(version = 1L)))
    assertFalse(hub.publish(documentChanged(version = 1L)))
  }

  @Test
  fun eventModelsRejectInvalidProgressAndSelectionCounts() {
    try {
      EditorDomainEvent.IndexingProgress(documentId, DocumentVersion(1L), 4L, 3L)
      throw AssertionError("Expected totalUnits validation")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }

    try {
      EditorDomainEvent.SelectionChanged(
        documentId,
        DocumentVersion(1L),
        selectionCount = 0,
        primaryRange = TextRange(TextOffset(0L), TextOffset(0L)),
      )
      throw AssertionError("Expected selectionCount validation")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }

  private fun documentChanged(version: Long) = EditorDomainEvent.DocumentChanged(
    documentId = documentId,
    documentVersion = DocumentVersion(version),
    changedRanges = listOf(TextRange(TextOffset(0L), TextOffset(2L))),
  )
}
