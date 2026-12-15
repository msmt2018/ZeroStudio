package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Document-specific facade over the generic scoped EditorEventPublisher. */
public class EditorChangePublisher(
  publisher: EventPublisher,
  source: String = EditorEventPublisher.DEFAULT_SOURCE,
) {
  private val delegate = EditorEventPublisher(publisher, source)

  public suspend fun publish(change: DocumentChange): DeliveryResult =
    delegate.publish(
      topic = EditorEventTopics.documentChanges,
      event = change,
      scopeId = DocumentEventScope.forDocument(change.documentId),
      correlationId = CorrelationId(change.operationId?.value ?: change.transactionId.value),
    )

  public fun tryPublish(change: DocumentChange): DeliveryResult =
    delegate.tryPublish(
      topic = EditorEventTopics.documentChanges,
      event = change,
      scopeId = DocumentEventScope.forDocument(change.documentId),
      correlationId = CorrelationId(change.operationId?.value ?: change.transactionId.value),
    )
}
