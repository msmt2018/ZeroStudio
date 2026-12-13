package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.DocumentSaveHandler
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.SaveResult
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import com.zerostudio.idea.editor.document.storage.PieceTreeEditorDocument
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDocumentEventBindingTest {
  @Test
  fun publishesOnlyTheCommittedDocumentVersionAfterMutation() = runBlocking {
    val documentId = DocumentId("document:binding-test")
    val document = PieceTreeEditorDocument(
      id = documentId,
      storage = PieceTreeDocumentBuffer.fromText("abc"),
      saveHandler = DocumentSaveHandler { SaveResult.Saved(it.version) },
    )
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val deliveryResults = mutableListOf<DeliveryResult>()
    val failures = mutableListOf<Exception>()
    val binding = EditorDocumentEventBinding(
      document = document,
      hub = hub,
      onDeliveryResult = { deliveryResults += it },
      onFailure = { failures += it },
    )
    try {
      val received = async(start = CoroutineStart.UNDISPATCHED) {
        hub.eventsFor(documentId).first()
      }
      val result = document.apply(
        EditTransaction(
          expectedVersion = document.version,
          edits = listOf(
            TextEdit(TextRange(TextOffset(1), TextOffset(2)), "X"),
          ),
        ),
      )

      assertTrue(result is EditApplyResult.Applied)
      val event = received.await().payload as EditorDomainEvent.DocumentChanged
      assertEquals(documentId, event.documentId)
      assertEquals(document.version, event.documentVersion)
      assertEquals(1, event.changedRanges.size)
      assertEquals(1, deliveryResults.size)
      assertTrue(deliveryResults.single() is DeliveryResult.Accepted)
      assertTrue(failures.isEmpty())
    } finally {
      binding.close()
      hub.close()
      core.close()
      document.close()
    }
  }
}
