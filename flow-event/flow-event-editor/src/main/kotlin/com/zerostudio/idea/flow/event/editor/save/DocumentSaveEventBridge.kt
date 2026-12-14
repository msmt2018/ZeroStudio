package com.zerostudio.idea.flow.event.editor.save

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.core.model.CorrelationId
import com.zerostudio.idea.flow.event.editor.api.EditorEventPublisher
import com.zerostudio.idea.flow.event.editor.api.EditorPersistenceTopics
import com.zerostudio.idea.flow.event.editor.lifecycle.DocumentEventScope
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import kotlinx.coroutines.CancellationException

/** Publishes revision-specific save lifecycle facts around the serialized save coordinator. */
public class DocumentSaveEventBridge(
  private val documentId: DocumentId,
  private val publisher: EditorEventPublisher,
  private val coordinator: DocumentSaveCoordinator,
  private val tracker: SaveRevisionTracker,
) {
  public suspend fun save(
    requestId: RequestId,
    targetRevision: DocumentRevision,
  ): RevisionedSaveResult {
    publish(SaveRequested(documentId, requestId, targetRevision), requestId)
    try {
      return when (
        val result = coordinator.save(requestId, targetRevision) {
          publish(SaveStarted(documentId, requestId, targetRevision), requestId)
        }
      ) {
        is RevisionedSaveResult.Saved -> {
          val state = tracker.state.value
          publish(
            SaveCompleted(
              documentId = documentId,
              requestId = requestId,
              savedRevision = result.revision,
              currentRevision = state.currentRevision,
              isDirty = state.isDirty,
            ),
            requestId,
          )
          result
        }
        is RevisionedSaveResult.Conflict -> {
          publish(
            SaveConflict(documentId, requestId, targetRevision, result.externalRevision),
            requestId,
          )
          result
        }
        is RevisionedSaveResult.Failed -> {
          publish(SaveFailed(documentId, requestId, targetRevision, result.failureCode), requestId)
          result
        }
      }
    } catch (cancelled: CancellationException) {
      publisher.tryPublish(
        topic = EditorPersistenceTopics.saveEvents,
        event = SaveCancelled(documentId, requestId, targetRevision),
        scopeId = DocumentEventScope.forDocument(documentId),
        correlationId = CorrelationId(requestId.value),
      )
      throw cancelled
    } catch (failure: Exception) {
      publisher.tryPublish(
        topic = EditorPersistenceTopics.saveEvents,
        event = SaveFailed(documentId, requestId, targetRevision, FailureCode.INTERNAL),
        scopeId = DocumentEventScope.forDocument(documentId),
        correlationId = CorrelationId(requestId.value),
      )
      throw failure
    }
  }

  private suspend fun publish(event: EditorSaveEvent, requestId: RequestId) {
    publisher.publish(
      topic = EditorPersistenceTopics.saveEvents,
      event = event,
      scopeId = DocumentEventScope.forDocument(documentId),
      correlationId = CorrelationId(requestId.value),
    )
  }
}
