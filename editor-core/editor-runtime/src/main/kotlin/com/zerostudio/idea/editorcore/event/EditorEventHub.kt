package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.CompletionAwareSubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Editor-specific adapter over the shared Flow Event core.
 *
 * The supplied publisher/subscriber may be the same application-level event bus. This facade
 * owns only the handles returned for its subscriptions; it never closes the shared bus or the
 * caller-owned CoroutineScope. Closing this facade cancels only subscriptions created through it.
 */
class EditorEventHub(
  private val publisher: EventPublisher,
  private val subscriber: EventSubscriber,
  private val coroutineScope: CoroutineScope,
) : EditorEventBus, AutoCloseable {

  private val closed = AtomicBoolean(false)
  private val subscriptionLock = Any()
  private val subscriptions = LinkedHashSet<TrackedSubscriptionHandle>()

  val activeSubscriptionCount: Int
    get() = synchronized(subscriptionLock) {
      subscriptions.removeAll { it.isCompleted }
      subscriptions.size
    }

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
    options: SubscriptionOptions<EditorDomainEvent>,
    handler: suspend (EventEnvelope<EditorDomainEvent>) -> Unit,
  ): SubscriptionHandle = synchronized(subscriptionLock) {
    checkOpen()
    val delegate = subscriber.subscribeIn(
      topic = DOMAIN_TOPIC,
      scopeId = scopeId,
      ownerScope = coroutineScope,
      options = options,
      onEvent = handler,
    )
    val tracked = TrackedSubscriptionHandle(delegate)
    subscriptions.add(tracked)
    // Register after insertion because completion may be reported synchronously.
    tracked.invokeOnCompletion { removeSubscription(tracked) }
    tracked
  }

  override fun eventsFor(documentId: DocumentId): Flow<EventEnvelope<EditorDomainEvent>> =
    events(EditorEventScopes.document(documentId))

  override fun close() {
    val toClose = synchronized(subscriptionLock) {
      if (!closed.compareAndSet(false, true)) return
      subscriptions.toList().also { subscriptions.clear() }
    }
    toClose.forEach { it.close() }
  }

  private fun checkOpen() {
    check(!closed.get()) { "Editor event hub is closed" }
  }

  private inner class TrackedSubscriptionHandle(
    private val delegate: SubscriptionHandle,
  ) : CompletionAwareSubscriptionHandle {
    override fun start(): Boolean = delegate.start()

    override val isActive: Boolean
      get() = delegate.isActive

    override val isCompleted: Boolean
      get() = delegate.isCompleted

    override suspend fun join() {
      try {
        delegate.join()
      } finally {
        removeSubscription(this)
      }
    }

    override suspend fun cancelAndJoin() {
      try {
        delegate.cancelAndJoin()
      } finally {
        removeSubscription(this)
      }
    }

    override fun close() {
      try {
        delegate.close()
      } finally {
        removeSubscription(this)
      }
    }

    override fun invokeOnCompletion(handler: (cause: Throwable?) -> Unit): DisposableHandle =
      checkNotNull(delegate as? CompletionAwareSubscriptionHandle) {
        "Editor subscriptions must expose their underlying Job completion"
      }.invokeOnCompletion(handler)
  }

  private fun removeSubscription(handle: TrackedSubscriptionHandle) {
    synchronized(subscriptionLock) {
      subscriptions.remove(handle)
    }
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
