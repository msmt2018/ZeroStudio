package com.zerostudio.idea.flow.event.editor.save

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

public sealed interface RevisionedSaveResult {
  public data class Saved(val revision: DocumentRevision) : RevisionedSaveResult
  public data class Conflict(val externalRevision: DocumentRevision?) : RevisionedSaveResult
  public data class Failed(val failureCode: FailureCode) : RevisionedSaveResult
}

/** Persists exactly the requested immutable document revision. */
public fun interface RevisionedSaveHandler {
  public suspend fun save(targetRevision: DocumentRevision): RevisionedSaveResult
}

/** Serializes physical writes per document so a late older save cannot overwrite a newer save. */
public class DocumentSaveCoordinator(
  private val tracker: SaveRevisionTracker,
  private val handler: RevisionedSaveHandler,
) {
  private val mutex = Mutex()

  public suspend fun save(
    requestId: RequestId,
    targetRevision: DocumentRevision,
    onStarted: suspend () -> Unit = {},
  ): RevisionedSaveResult = mutex.withLock {
    if (targetRevision < tracker.state.value.lastSavedRevision) {
      return@withLock RevisionedSaveResult.Conflict(externalRevision = null)
    }
    tracker.onSaveStarted(requestId, targetRevision)
    try {
      onStarted()
      when (val result = handler.save(targetRevision)) {
        is RevisionedSaveResult.Saved -> {
          require(result.revision == targetRevision) {
            "Save handler persisted a revision different from the requested snapshot"
          }
          tracker.onSaveCompleted(requestId, result.revision)
          result
        }
        is RevisionedSaveResult.Conflict -> {
          tracker.onSaveFailed(requestId)
          result
        }
        is RevisionedSaveResult.Failed -> {
          tracker.onSaveFailed(requestId)
          result
        }
      }
    } catch (cancelled: CancellationException) {
      tracker.onSaveFailed(requestId)
      throw cancelled
    } catch (failure: Exception) {
      tracker.onSaveFailed(requestId)
      throw failure
    }
  }
}
