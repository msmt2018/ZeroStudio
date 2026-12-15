package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.core.api.EventSubscriber
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/** Document-specific facade over the generic scoped EditorEventSubscriber. */
public class EditorChangeSubscriber(
  subscriber: EventSubscriber,
) {
  private val delegate = EditorEventSubscriber(subscriber)

  public fun events(documentId: DocumentId): Flow<EventEnvelope<DocumentChange>> =
    delegate.events(
      topic = EditorEventTopics.documentChanges,
      scopeId = DocumentEventScope.forDocument(documentId),
    )

  public fun subscribeIn(
    documentId: DocumentId,
    ownerScope: CoroutineScope,
    options: SubscriptionOptions<DocumentChange> = SubscriptionOptions(),
    onChange: suspend (EventEnvelope<DocumentChange>) -> Unit,
  ): SubscriptionHandle =
    delegate.subscribeIn(
      topic = EditorEventTopics.documentChanges,
      scopeId = DocumentEventScope.forDocument(documentId),
      ownerScope = ownerScope,
      options = options,
      onEvent = onChange,
    )
}
