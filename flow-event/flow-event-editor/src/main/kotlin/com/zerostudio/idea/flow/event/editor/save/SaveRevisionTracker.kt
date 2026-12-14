package com.zerostudio.idea.flow.event.editor.save

import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

public data class SaveRevisionState(
  public val currentRevision: DocumentRevision,
  public val lastSavedRevision: DocumentRevision,
  public val activeSaveCount: Int,
) {
  public val isDirty: Boolean
    get() = currentRevision != lastSavedRevision
}

/**
 * Tracks exact saved revisions. The owning save coordinator must serialize physical writes for
 * one document so an older save cannot overwrite a newer persisted snapshot after completion.
 */
public class SaveRevisionTracker(
  initialRevision: DocumentRevision,
  initialSavedRevision: DocumentRevision = initialRevision,
) {
  private val lock = Any()
  private val activeSaves = LinkedHashMap<RequestId, DocumentRevision>()
  private val mutableState = MutableStateFlow(
    SaveRevisionState(initialRevision, initialSavedRevision, 0),
  )

  init {
    require(initialSavedRevision <= initialRevision) {
      "Initial saved revision cannot exceed the current document revision"
    }
  }

  public val state: StateFlow<SaveRevisionState> = mutableState.asStateFlow()

  public fun onDocumentRevisionAdvanced(revision: DocumentRevision) {
    synchronized(lock) {
      val current = mutableState.value
      require(revision >= current.currentRevision) {
        "Document revision cannot move backwards"
      }
      publish(current.copy(currentRevision = revision))
    }
  }

  public fun onSaveStarted(requestId: RequestId, targetRevision: DocumentRevision) {
    synchronized(lock) {
      val current = mutableState.value
      require(targetRevision <= current.currentRevision) {
        "Cannot save a revision that has not been committed"
      }
      require(targetRevision >= current.lastSavedRevision) {
        "A save cannot move the persisted document revision backwards"
      }
      require(activeSaves.putIfAbsent(requestId, targetRevision) == null) {
        "Save request ID is already active"
      }
      publish(current.copy(activeSaveCount = activeSaves.size))
    }
  }

  public fun onSaveCompleted(requestId: RequestId, savedRevision: DocumentRevision): SaveRevisionState {
    synchronized(lock) {
      val target = checkNotNull(activeSaves[requestId]) {
        "Save completion does not match an active request"
      }
      require(target == savedRevision) {
        "Save completion revision does not match the requested snapshot"
      }
      activeSaves.remove(requestId)
      val current = mutableState.value
      val lastSaved = maxOf(current.lastSavedRevision, savedRevision)
      return publish(current.copy(lastSavedRevision = lastSaved, activeSaveCount = activeSaves.size))
    }
  }

  public fun onSaveFailed(requestId: RequestId): SaveRevisionState {
    synchronized(lock) {
      checkNotNull(activeSaves.remove(requestId)) { "Save failure does not match an active request" }
      return publish(mutableState.value.copy(activeSaveCount = activeSaves.size))
    }
  }

  private fun publish(state: SaveRevisionState): SaveRevisionState {
    mutableState.value = state
    return state
  }
}
