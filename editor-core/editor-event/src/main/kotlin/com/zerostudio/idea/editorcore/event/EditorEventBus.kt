package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow

/**
 * Public runtime boundary for publishing and observing discrete editor-domain events.
 *
 * The bus is process-local and non-durable. Subscribers own their collection jobs; the bus never
 * creates or cancels a collector on their behalf.
 */
interface EditorEventBus : AutoCloseable {
  /** Hot broadcast stream; events emitted before collection are not replayed. */
  val events: SharedFlow<EditorEventEnvelope>

  /** Publish with the configured backpressure policy. Coroutine cancellation propagates. */
  suspend fun publish(event: EditorDomainEvent): Boolean

  /** Attempt publication without suspending. False means closed or admission failed. */
  fun tryPublish(event: EditorDomainEvent): Boolean

  /** Cold stream limited to events whose logical document identity matches [documentId]. */
  fun eventsFor(documentId: DocumentId): Flow<EditorEventEnvelope>
}
