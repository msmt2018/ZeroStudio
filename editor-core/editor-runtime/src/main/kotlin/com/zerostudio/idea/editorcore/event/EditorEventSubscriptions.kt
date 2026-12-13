package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapNotNull

/**
 * Typed, domain-specific subscription surfaces over the shared EditorEventHub topic.
 *
 * Every returned Flow is cold and preserves the underlying Flow Event collector's ordering,
 * cancellation and backpressure. Managed subscriptions use the same hub-owned registry and
 * caller-owned CoroutineScope as [EditorEventHub.subscribe]. These adapters filter payload types;
 * they do not create another event bus, queue, scope owner or delivery guarantee.
 *
 * Producers remain responsible for publishing facts on the matching document/workspace/file/host
 * scope. In particular, text transaction events must come from an authoritative committed receipt,
 * and file events must come from provider/watch/operation outcomes rather than UI requests.
 */

/** Committed text transactions for one document; payloads never contain inserted/deleted text. */
fun EditorEventHub.textEventsFor(
  documentId: DocumentId,
): Flow<EditorTextEvent.TransactionCommitted> =
  eventsFor(documentId).mapNotNull { envelope ->
    envelope.payload as? EditorTextEvent.TransactionCommitted
  }

/** Coarse committed document changes for consumers that do not need transaction receipts. */
fun EditorEventHub.documentChangesFor(
  documentId: DocumentId,
): Flow<EditorDomainEvent.DocumentChanged> =
  eventsFor(documentId).mapNotNull { envelope ->
    envelope.payload as? EditorDomainEvent.DocumentChanged
  }

/** File/provider facts scoped to a workspace's resource tree. */
fun EditorEventHub.fileEventsForWorkspace(
  workspaceId: String,
): Flow<EditorFileEvent> =
  events(EditorEventScopes.workspace(workspaceId)).mapNotNull { envelope ->
    envelope.payload as? EditorFileEvent
  }

/** File/provider facts scoped to one opaque file identity, never a raw path or URI. */
fun EditorEventHub.fileEventsForFile(
  fileId: String,
): Flow<EditorFileEvent> =
  events(EditorEventScopes.file(fileId)).mapNotNull { envelope ->
    envelope.payload as? EditorFileEvent
  }

/** Android host lifecycle facts scoped to one opaque host identity. */
fun EditorEventHub.hostLifecycleEventsFor(
  hostId: String,
): Flow<AndroidHostLifecycleChanged> =
  events(EditorEventScopes.host(hostId)).mapNotNull { envelope ->
    envelope.payload as? AndroidHostLifecycleChanged
  }

/**
 * Managed text transaction subscription retaining Flow Event metadata for tracing/correlation.
 * The returned handle must be cancelled/joined by the owner when the document session ends.
 */
fun EditorEventHub.subscribeTextEvents(
  documentId: DocumentId,
  options: SubscriptionOptions,
  handler: suspend (EditorTextEvent.TransactionCommitted, EventMetadata) -> Unit,
): SubscriptionHandle = subscribe(EditorEventScopes.document(documentId), options) { envelope ->
  val event = envelope.payload
  if (event is EditorTextEvent.TransactionCommitted) {
    handler(event, envelope.metadata)
  }
}

/**
 * Managed workspace file subscription. The handler receives the original event metadata and
 * only EditorFileEvent payloads; unrelated editor-domain events are ignored.
 */
fun EditorEventHub.subscribeWorkspaceFileEvents(
  workspaceId: String,
  options: SubscriptionOptions,
  handler: suspend (EditorFileEvent, EventMetadata) -> Unit,
): SubscriptionHandle = subscribe(EditorEventScopes.workspace(workspaceId), options) { envelope ->
  val event = envelope.payload
  if (event is EditorFileEvent) handler(event, envelope.metadata)
}

/** Managed subscription for file operations/resource changes belonging to one opaque file ID. */
fun EditorEventHub.subscribeFileEvents(
  fileId: String,
  options: SubscriptionOptions,
  handler: suspend (EditorFileEvent, EventMetadata) -> Unit,
): SubscriptionHandle = subscribe(EditorEventScopes.file(fileId), options) { envelope ->
  val event = envelope.payload
  if (event is EditorFileEvent) handler(event, envelope.metadata)
}

/** Managed Android lifecycle subscription for one host ID. */
fun EditorEventHub.subscribeHostLifecycleEvents(
  hostId: String,
  options: SubscriptionOptions,
  handler: suspend (AndroidHostLifecycleChanged, EventMetadata) -> Unit,
): SubscriptionHandle = subscribe(EditorEventScopes.host(hostId), options) { envelope ->
  val event = envelope.payload
  if (event is AndroidHostLifecycleChanged) handler(event, envelope.metadata)
}

/** Explicit scope helper for integrations that already own a validated domain scope. */
fun EditorEventHub.domainEventsIn(
  scopeId: ScopeId,
) = events(scopeId)
