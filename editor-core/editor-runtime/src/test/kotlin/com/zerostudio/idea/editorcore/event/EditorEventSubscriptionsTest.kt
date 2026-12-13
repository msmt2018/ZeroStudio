package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEventSubscriptionsTest {
  @Test
  fun typedColdFlowsReceiveOnlyTheirDomainPayloadWithinTheRequestedScope() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val documentId = DocumentId("typed-events-document")
    val workspaceId = "typed-events-workspace"
    val hostId = "typed-events-host"
    val documentScope = EditorEventScopes.document(documentId)
    val workspaceScope = EditorEventScopes.workspace(workspaceId)
    val hostScope = EditorEventScopes.host(hostId)

    val text = async(start = CoroutineStart.UNDISPATCHED) {
      hub.textEventsFor(documentId).take(1).toList()
    }
    val textEnvelope = async(start = CoroutineStart.UNDISPATCHED) {
      hub.textEventEnvelopesFor(documentId).take(1).toList()
    }
    val session = async(start = CoroutineStart.UNDISPATCHED) {
      hub.sessionLifecycleEventsFor(documentId).take(1).toList()
    }
    val file = async(start = CoroutineStart.UNDISPATCHED) {
      hub.fileEventsForWorkspace(workspaceId).take(1).toList()
    }
    val host = async(start = CoroutineStart.UNDISPATCHED) {
      hub.hostLifecycleEventsFor(hostId).take(1).toList()
    }

    val textEvent = EditorTextEvent.TransactionCommitted(
      documentId = documentId,
      documentVersion = DocumentVersion(2L),
      transactionId = "transaction-2",
      changedRanges = listOf(TextRange(TextOffset(4L), TextOffset(9L))),
      editCount = 1,
      insertedUtf8Bytes = 5L,
      deletedUtf8Bytes = 0L,
      origin = EditorTextEvent.EditOrigin.IME,
    )
    val fileEvent = EditorFileEvent.ResourceChanged(
      resourceUri = "content://provider/workspace/file.txt",
      change = EditorFileEvent.Change.MODIFIED,
      isDirectory = false,
      documentId = documentId,
      documentVersion = DocumentVersion(2L),
      providerRevision = "provider-revision-2",
    )
    val hostEvent = AndroidHostLifecycleChanged(
      hostId = hostId,
      transition = AndroidHostLifecycleChanged.Transition.STARTED,
    )
    val sessionEvent = EditorDomainEvent.SessionLifecycle(
      documentId = documentId,
      documentVersion = DocumentVersion(2L),
      transition = EditorDomainEvent.SessionLifecycle.Transition.CREATED,
    )

    val textMetadata = EditorEventMetadata.forScope(documentScope)
    assertTrue(hub.tryPublish(textEvent, documentScope, textMetadata) is DeliveryResult.Accepted)
    assertTrue(hub.tryPublish(sessionEvent, documentScope, textMetadata) is DeliveryResult.Accepted)
    assertTrue(hub.tryPublish(fileEvent, workspaceScope, EditorEventMetadata.forScope(workspaceScope)) is DeliveryResult.Accepted)
    assertTrue(hub.tryPublish(hostEvent, hostScope, EditorEventMetadata.forScope(hostScope)) is DeliveryResult.Accepted)

    assertEquals(textEvent, text.await().single())
    assertEquals(textEvent, textEnvelope.await().single().payload)
    assertEquals(textMetadata, textEnvelope.await().single().metadata)
    assertEquals(sessionEvent, session.await().single())
    assertEquals(fileEvent, file.await().single())
    assertEquals(hostEvent, host.await().single())

    hub.close()
    core.close()
  }

  @Test
  fun managedTextSubscriptionPreservesEventMetadata() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val documentId = DocumentId("managed-text-document")
    val scope = EditorEventScopes.document(documentId)
    val event = EditorTextEvent.TransactionCommitted(
      documentId = documentId,
      documentVersion = DocumentVersion(2L),
      transactionId = "managed-transaction",
      changedRanges = listOf(TextRange(TextOffset(0L), TextOffset(3L))),
      editCount = 1,
      insertedUtf8Bytes = 3L,
      deletedUtf8Bytes = 0L,
      origin = EditorTextEvent.EditOrigin.KEYBOARD,
    )
    val metadata = EditorEventMetadata.forScope(scope)
    val received = CompletableDeferred<Pair<EditorTextEvent.TransactionCommitted, EventMetadata>>()
    val handle = hub.subscribeTextEvents(
      documentId = documentId,
      options = SubscriptionOptions("managed-text-subscription"),
    ) { payload, eventMetadata ->
      received.complete(payload to eventMetadata)
    }

    assertTrue(hub.tryPublish(event, scope, metadata) is DeliveryResult.Accepted)
    val (actualEvent, actualMetadata) = withTimeout(2_000L) { received.await() }
    assertEquals(event, actualEvent)
    assertEquals(metadata, actualMetadata)

    handle.cancelAndJoin()
    hub.close()
    core.close()
  }


  @Test
  fun managedDocumentAndSessionSubscriptionsPreserveMetadata() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val documentId = DocumentId("document-session-subscriptions")
    val scope = EditorEventScopes.document(documentId)
    val metadata = EditorEventMetadata.forScope(scope)
    val documentEvent = EditorDomainEvent.DocumentChanged(
      documentId = documentId,
      documentVersion = DocumentVersion(3L),
      changedRanges = listOf(TextRange(TextOffset(1L), TextOffset(2L))),
    )
    val sessionEvent = EditorDomainEvent.SessionLifecycle(
      documentId = documentId,
      documentVersion = DocumentVersion(3L),
      transition = EditorDomainEvent.SessionLifecycle.Transition.CLOSED,
    )
    val documentReceived = CompletableDeferred<Pair<EditorDomainEvent.DocumentChanged, EventMetadata>>()
    val sessionReceived = CompletableDeferred<Pair<EditorDomainEvent.SessionLifecycle, EventMetadata>>()
    val documentHandle = hub.subscribeDocumentChanges(
      documentId,
      SubscriptionOptions("document-change-subscription"),
    ) { event, eventMetadata ->
      documentReceived.complete(event to eventMetadata)
    }
    val sessionHandle = hub.subscribeSessionLifecycleEvents(
      documentId,
      SubscriptionOptions("session-lifecycle-subscription"),
    ) { event, eventMetadata ->
      sessionReceived.complete(event to eventMetadata)
    }

    assertTrue(hub.tryPublish(documentEvent, scope, metadata) is DeliveryResult.Accepted)
    assertTrue(hub.tryPublish(sessionEvent, scope, metadata) is DeliveryResult.Accepted)
    assertEquals(documentEvent to metadata, withTimeout(2_000L) { documentReceived.await() })
    assertEquals(sessionEvent to metadata, withTimeout(2_000L) { sessionReceived.await() })

    documentHandle.cancelAndJoin()
    sessionHandle.cancelAndJoin()
    hub.close()
    core.close()
  }

  @Test
  fun workspaceAndFileScopesRemainIndependent() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val workspaceId = "scope-workspace"
    val fileId = "opaque-file-id"
    val workspaceEvents = async(start = CoroutineStart.UNDISPATCHED) {
      hub.fileEventsForWorkspace(workspaceId).take(1).toList()
    }
    val fileEvents = async(start = CoroutineStart.UNDISPATCHED) {
      hub.fileEventsForFile(fileId).take(1).toList()
    }
    val workspaceScope = EditorEventScopes.workspace(workspaceId)
    val fileScope = EditorEventScopes.file(fileId)
    val workspaceEvent = EditorFileEvent.ResourceChanged(
      resourceUri = "content://provider/workspace/root.txt",
      change = EditorFileEvent.Change.CREATED,
      isDirectory = false,
    )
    val fileEvent = EditorFileEvent.ResourceChanged(
      resourceUri = "content://provider/workspace/item.txt",
      change = EditorFileEvent.Change.RENAMED,
      isDirectory = false,
    )

    assertTrue(hub.tryPublish(workspaceEvent, workspaceScope, EditorEventMetadata.forScope(workspaceScope)) is DeliveryResult.Accepted)
    assertTrue(hub.tryPublish(fileEvent, fileScope, EditorEventMetadata.forScope(fileScope)) is DeliveryResult.Accepted)
    assertEquals(workspaceEvent, workspaceEvents.await().single())
    assertEquals(fileEvent, fileEvents.await().single())

    hub.close()
    core.close()
  }
}
