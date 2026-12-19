package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorEventHubTest {

  private val documentId = DocumentId("document:test")

  @Test
  fun publishUsesFlowEventEnvelopeAndCoreSequence() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val scope = EditorEventScopes.document(documentId)
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      hub.events(scope).first()
    }

    val result = hub.publish(documentChanged(1L), scope)
    assertTrue(result is DeliveryResult.Accepted)

    val envelope = received.await()
    assertEquals(EditorEventHub.DOMAIN_TOPIC.id, envelope.topicId)
    assertEquals(scope, envelope.metadata.scopeId)
    assertNotNull(envelope.metadata.sequence)
    assertEquals(DocumentVersion(1L), envelope.payload.documentVersion)

    hub.close()
    core.close()
  }

  @Test
  fun documentConvenienceFlowUsesStableDocumentScope() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val otherDocument = DocumentId("document:other")
    val scope = EditorEventScopes.document(documentId)
    val otherScope = EditorEventScopes.document(otherDocument)
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      hub.eventsFor(documentId).first()
    }

    hub.publish(documentChanged(2L, otherDocument), otherScope)
    hub.publish(documentChanged(3L), scope)

    assertEquals(documentId, received.await().payload.documentId)
    hub.close()
    core.close()
  }

  @Test
  fun closingEditorFacadeDoesNotCloseSharedFlowEventBus() = runBlocking {
    val core = InMemoryEventBus()
    val first = EditorEventHub(core, core, this)
    val scope = ScopeId("editor:test")
    first.close()

    val second = EditorEventHub(core, core, this)
    val received = async(start = CoroutineStart.UNDISPATCHED) {
      second.events(scope).first()
    }
    val result = second.publish(documentChanged(4L), scope)

    assertTrue(result is DeliveryResult.Accepted)
    assertEquals(DocumentVersion(4L), received.await().payload.documentVersion)

    second.close()
    core.close()
  }

  @Test
  fun subscribeUsesCoreManagedHandleAndRegistry() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val scope = ScopeId("editor:subscription-test")
    val received = CompletableDeferred<DocumentVersion>()
    val handle = hub.subscribe(scope) { envelope ->
      received.complete(requireNotNull(envelope.payload.documentVersion))
    }

    withTimeout(2_000L) {
      while (core.subscriberCount(EditorEventHub.DOMAIN_TOPIC, scope) == 0) yield()
    }
    val result = hub.publish(documentChanged(5L), scope)

    assertTrue(result is DeliveryResult.Accepted)
    assertEquals(DocumentVersion(5L), received.await())
    handle.cancelAndJoin()
    assertEquals(0, hub.activeSubscriptionCount)

    hub.close()
    core.close()
  }

  @Test
  fun ownerCancellationAutomaticallyRemovesTrackedSubscription() = runBlocking {
    val core = InMemoryEventBus()
    val owner = SupervisorJob()
    val hub = EditorEventHub(core, core, CoroutineScope(coroutineContext + owner))
    val scope = ScopeId("editor:owner-cancellation-test")

    hub.subscribe(scope) { }
    withTimeout(2_000L) {
      while (core.subscriberCount(EditorEventHub.DOMAIN_TOPIC, scope) == 0) yield()
    }
    assertEquals(1, hub.activeSubscriptionCount)

    owner.cancelAndJoin()

    assertEquals(0, hub.activeSubscriptionCount)
    hub.close()
    core.close()
  }

  @Test
  fun metadataCannotPublishIntoADifferentScope() = runBlocking {
    val core = InMemoryEventBus()
    val hub = EditorEventHub(core, core, this)
    val requestedScope = ScopeId("editor:requested")
    val metadataScope = ScopeId("editor:metadata")

    try {
      hub.publish(
        documentChanged(1L),
        requestedScope,
        EditorEventMetadata.forScope(metadataScope),
      )
      throw AssertionError("Expected mismatched scope validation")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }

    hub.close()
    core.close()
  }

  @Test
  fun documentChangeRequiresRangesUnlessItIsAFullReplacement() {
    try {
      EditorDomainEvent.DocumentChanged(
        documentId = documentId,
        documentVersion = DocumentVersion(1L),
        changedRanges = emptyList(),
      )
      throw AssertionError("Expected empty-range validation")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }

    assertTrue(
      EditorDomainEvent.DocumentChanged(
        documentId = documentId,
        documentVersion = DocumentVersion(2L),
        changedRanges = emptyList(),
        isFullReplacement = true,
      ).isFullReplacement,
    )
  }

  private fun documentChanged(
    version: Long,
    id: DocumentId = documentId,
  ) = EditorDomainEvent.DocumentChanged(
    documentId = id,
    documentVersion = DocumentVersion(version),
    changedRanges = listOf(TextRange(TextOffset(0L), TextOffset(2L))),
  )
}
