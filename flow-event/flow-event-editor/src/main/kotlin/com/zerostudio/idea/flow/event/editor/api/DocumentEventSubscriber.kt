package com.zerostudio.idea.flow.event.editor.api
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import kotlinx.coroutines.flow.Flow
public interface DocumentEventSubscriber { fun events(scopeId: ScopeId): Flow<EventEnvelope<DocumentChange>> }
public class CoreDocumentEventSubscriber(private val subscriber: EventSubscriber) : DocumentEventSubscriber {
 override fun events(scopeId: ScopeId): Flow<EventEnvelope<DocumentChange>> = subscriber.events(CoreDocumentEventPublisher.TOPIC, scopeId)
}