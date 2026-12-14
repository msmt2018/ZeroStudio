package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/**
 * Publishes committed document deltas through the shared Core topic/scope partition.
 *
 * Admission is not consumer acknowledgement. A rejected tryPublish must be handled by the
 * document stream owner; it must never be interpreted as rollback of the already committed edit.
 */
public class EditorChangePublisher(
  private val publisher: EventPublisher,
  private val source: String = DEFAULT_SOURCE,
) {
  init {
    require(source.isNotBlank()) { "Editor event source must not be blank" }
  }

  public suspend fun publish(change: DocumentChange): DeliveryResult =
    publisher.publish(EditorEventTopics.documentChanges, change, metadataFor(change))

  public fun tryPublish(change: DocumentChange): DeliveryResult =
    publisher.tryPublish(EditorEventTopics.documentChanges, change, metadataFor(change))

  private fun metadataFor(change: DocumentChange): EventMetadata {
    val correlationValue = change.operationId?.value ?: change.transactionId.value
    return EventMetadata(
      correlationId = CorrelationId(correlationValue),
      source = source,
      scopeId = DocumentEventScope.forDocument(change.documentId),
      schemaVersion = EditorEventTopics.documentChanges.schemaVersion,
    )
  }

  public companion object {
    public const val DEFAULT_SOURCE: String = "flow-event-editor"
  }
}
