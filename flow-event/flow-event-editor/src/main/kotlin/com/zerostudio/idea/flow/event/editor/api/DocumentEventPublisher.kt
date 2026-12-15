package com.zerostudio.idea.flow.event.editor.api
import com.zerostudio.idea.flow.event.core.api.EventPublisher
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
public interface DocumentEventPublisher {
 suspend fun publish(change: DocumentChange, metadata: EventMetadata): DeliveryResult
 fun tryPublish(change: DocumentChange, metadata: EventMetadata): DeliveryResult
}
/** Core adapter. Admission is not a consumer-processing acknowledgement. */
public class CoreDocumentEventPublisher(private val publisher: EventPublisher) : DocumentEventPublisher {
 override suspend fun publish(change: DocumentChange, metadata: EventMetadata): DeliveryResult = publisher.publish(TOPIC, change, metadata)
 override fun tryPublish(change: DocumentChange, metadata: EventMetadata): DeliveryResult = publisher.tryPublish(TOPIC, change, metadata)
 public companion object {
  public val TOPIC: EventTopic<DocumentChange> = EventTopic.of("zerostudio.editor.document.change", schemaVersion = 1)
 }
}