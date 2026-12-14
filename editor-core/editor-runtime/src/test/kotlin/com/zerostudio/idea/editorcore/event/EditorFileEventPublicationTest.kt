package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorFileEventPublicationTest {

  @Test
  fun fileScopedPublicationUsesOpaqueFileScope() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val publisher = EditorFileEventPublisher(hub)
    val fileId = "opaque-file-17"
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      hub.events(EditorEventScopes.file(fileId)).take(2).toList()
    }

    val changed = publisher.tryPublishFileEvent(
      fileId,
      EditorFileEvent.ResourceChanged(
        resourceUri = "content://provider/document/17",
        change = EditorFileEvent.Change.PERMISSION_CHANGED,
        isDirectory = false,
      ),
    )
    val completed = publisher.publishFileEvent(
      fileId,
      EditorFileEvent.OperationCompleted(
        operationId = "rename-17",
        operation = EditorFileEvent.OperationCompleted.Operation.RENAME,
        outcome = EditorFileEvent.OperationCompleted.Outcome.SUCCEEDED,
        sourceUri = "content://provider/document/17",
        destinationUri = "content://provider/document/18",
        affectedUris = listOf("content://provider/document/18"),
      ),
    )

    assertTrue(changed is DeliveryResult.Accepted)
    assertTrue(completed is DeliveryResult.Accepted)
    val events = received.await().map { it.payload }
    assertEquals(2, events.size)
    assertEquals(
      EditorFileEvent.Change.PERMISSION_CHANGED,
      (events[0] as EditorFileEvent.ResourceChanged).change,
    )
    assertEquals(
      EditorFileEvent.OperationCompleted.Operation.RENAME,
      (events[1] as EditorFileEvent.OperationCompleted).operation,
    )

    hub.close()
    core.close()
  }

  @Test
  fun resourceAndOperationFactsUseWorkspaceScopeWithoutFilePayloads() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val publisher = EditorFileEventPublisher(hub)
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      hub.events(EditorEventScopes.workspace("workspace-1")).take(2).toList()
    }

    val resourceResult = publisher.tryPublishWorkspaceEvent(
      "workspace-1",
      EditorFileEvent.ResourceChanged(
        resourceUri = "content://provider/tree/source.txt",
        change = EditorFileEvent.Change.MODIFIED,
        isDirectory = false,
        providerRevision = "revision-9",
      ),
    )
    val operationResult = publisher.publishWorkspaceEvent(
      "workspace-1",
      EditorFileEvent.OperationCompleted(
        operationId = "copy-transaction-9",
        operation = EditorFileEvent.OperationCompleted.Operation.COPY,
        outcome = EditorFileEvent.OperationCompleted.Outcome.SUCCEEDED,
        sourceUri = "content://provider/tree/source.txt",
        destinationUri = "content://provider/tree/copy.txt",
        affectedUris = listOf(
          "content://provider/tree/source.txt",
          "content://provider/tree/copy.txt",
        ),
      ),
    )

    assertTrue(resourceResult is DeliveryResult.Accepted)
    assertTrue(operationResult is DeliveryResult.Accepted)
    val events = received.await().map { it.payload }
    assertEquals(EditorFileEvent.Change.MODIFIED, (events[0] as EditorFileEvent.ResourceChanged).change)
    assertEquals(
      EditorFileEvent.OperationCompleted.Outcome.SUCCEEDED,
      (events[1] as EditorFileEvent.OperationCompleted).outcome,
    )

    hub.close()
    core.close()
  }
}
