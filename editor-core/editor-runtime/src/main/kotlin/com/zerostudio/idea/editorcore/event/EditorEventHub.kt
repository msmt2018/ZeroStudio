package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.subscribe
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Editor-specific adapter over the shared Flow Event core.
 *
 * The supplied publisher/subscriber may be the same application-level InMemoryEventBus. This
 * facade owns only its SubscriptionRegistry and never closes the shared bus or caller CoroutineScope.
 * Scope owners release Flow Event scope metadata after all publishers and subscriptions have stopped.
 */
class EditorEventHub(
  private val publisher: EventPublisher,
  private val subscriber: EventSubscriber,
  private val coroutineScope: CoroutineScope,
  private val subscriptions: SubscriptionRegistry = SubscriptionRegistry(),
) : EditorEventBus, AutoCloseable {

  private val closed = AtomicBoolean(false)

  val activeSubscriptionCount: Int
    get() = subscriptions.activeCount

  override suspend fun publish(
    event: EditorDomainEvent,
    scopeId: ScopeId,
    metadata: EventMetadata,
  ): DeliveryResult {
    checkOpen()
    require(metadata.scopeId == scopeId) {
      "Event metadata scopeId must match the requested editor event scope"
    }
    return publisher.publish(DOMAIN_TOPIC, event, metadata)
  }

  override fun tryPublish(
    event: EditorDomainEvent,
    scopeId: ScopeId,
    metadata: EventMetadata,
  ): DeliveryResult {
    checkOpen()
    require(metadata.scopeId == scopeId) {
      "Event metadata scopeId must match the requested editor event scope"
    }
    return publisher.tryPublish(DOMAIN_TOPIC, event, metadata)
  }

  override fun events(scopeId: ScopeId): Flow<EventEnvelope<EditorDomainEvent>> {
    checkOpen()
    return subscriber.events(DOMAIN_TOPIC, scopeId)
  }

  override fun subscribe(
    scopeId: ScopeId,
    options: SubscriptionOptions,
    handler: suspend (EventEnvelope<EditorDomainEvent>) -> Unit,
  ): SubscriptionHandle {
    checkOpen()
    return subscriber.subscribe(
      topic = DOMAIN_TOPIC,
      scopeId = scopeId,
      coroutineScope = coroutineScope,
      registry = subscriptions,
      options = options,
      handler = handler,
    )
  }

  override fun eventsFor(documentId: DocumentId): Flow<EventEnvelope<EditorDomainEvent>> =
    events(EditorEventScopes.document(documentId))

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      // The publisher/subscriber are normally application-scoped and shared.
      subscriptions.close()
    }
  }

  private fun checkOpen() {
    check(!closed.get()) { "Editor event hub is closed" }
  }

  companion object {
    val DOMAIN_TOPIC: EventTopic<EditorDomainEvent> =
      EventTopic.of("zerostudio.editor.domain", schemaVersion = 2)
  }
}

object EditorEventScopes {
  val APPLICATION: ScopeId = ScopeId("editor:application")

  fun document(documentId: DocumentId): ScopeId =
    ScopeId("editor:document:${documentId.value}")

  /** Stable scope for a workspace-owned file tree or file operation stream. */
  fun workspace(workspaceId: String): ScopeId =
    ScopeId("editor:workspace:${requireScopeToken(workspaceId)}")

  /** Stable scope for one opaque file/resource identity; never use a raw path or URI. */
  fun file(fileId: String): ScopeId =
    ScopeId("editor:file:${requireScopeToken(fileId)}")

  /** Isolates Android host lifecycle events without retaining the host object. */
  fun host(hostId: String): ScopeId =
    ScopeId("editor:host:${requireScopeToken(hostId)}")

  private fun requireScopeToken(value: String): String {
    require(value.isNotBlank() && value.length <= 128) {
      "Editor scope tokens must contain 1..128 characters"
    }
    require(value.none { it.isISOControl() }) { "Editor scope tokens cannot contain control characters" }
    return value
  }
}

object EditorEventMetadata {
  fun forScope(scopeId: ScopeId): EventMetadata =
    EventMetadata(source = "editor-core", scopeId = scopeId, schemaVersion = EditorEventHub.DOMAIN_TOPIC.schemaVersion)
}
