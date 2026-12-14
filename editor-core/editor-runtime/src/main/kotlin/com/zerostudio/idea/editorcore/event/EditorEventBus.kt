package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import kotlinx.coroutines.flow.Flow

/**
 * Editor-domain facade over Flow Event.
 *
 * Event delivery, scope partitioning, buffering, sequencing, failure isolation and managed
 * subscription jobs are owned by flow-event-core. This API supplies editor payloads and
 * document-scope conventions; it does not create a second event bus.
 */
interface EditorEventBus {
  suspend fun publish(
    event: EditorDomainEvent,
    scopeId: ScopeId,
    metadata: EventMetadata = EditorEventMetadata.forScope(scopeId),
  ): DeliveryResult

  fun tryPublish(
    event: EditorDomainEvent,
    scopeId: ScopeId,
    metadata: EventMetadata = EditorEventMetadata.forScope(scopeId),
  ): DeliveryResult

  /** Cold view of the shared Flow Event topic partition for the exact scope. */
  fun events(scopeId: ScopeId): Flow<EventEnvelope<EditorDomainEvent>>

  fun eventsFor(documentId: DocumentId): Flow<EventEnvelope<EditorDomainEvent>> =
    events(EditorEventScopes.document(documentId))

  fun subscribe(
    scopeId: ScopeId,
    options: SubscriptionOptions<EditorDomainEvent> = SubscriptionOptions(),
    handler: suspend (EventEnvelope<EditorDomainEvent>) -> Unit,
  ): SubscriptionHandle
}
