package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Serializes one consumer's transaction projection and advances its cursor only after atomic apply.
 *
 * The processor never owns document storage and never attempts an implicit rebase. A gap pauses
 * the consumer until an explicit recovery owner installs a validated snapshot state.
 */
public class DocumentChangeProcessor(
  initialState: ConsumerRevisionState,
  private val applier: DocumentChangeApplier,
) {
  private val mutex = Mutex()
  private val mutableState = MutableStateFlow(initialState)

  public val state: StateFlow<ConsumerRevisionState> = mutableState.asStateFlow()

  public suspend fun accept(change: DocumentChange): ChangeApplyResult = mutex.withLock {
    val current = mutableState.value
    when (val continuity = ChangeContinuityValidator.validate(current, change)) {
      ChangeContinuity.Contiguous -> {
        val projectionResult =
          try {
            applier.apply(change)
          } catch (cancelled: CancellationException) {
            mutableState.value = current.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
            throw cancelled
          } catch (failure: Exception) {
            mutableState.value = current.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
            throw failure
          }
        when (projectionResult) {
          ProjectionApplyResult.Applied -> {
            val next =
              current.copy(
                revision = change.afterRevision,
                sequence = change.sequence,
                syncState = ConsumerSyncState.SYNCHRONIZED,
                lastTransactionId = change.transactionId,
              )
            mutableState.value = next
            ChangeApplyResult.Applied(next)
          }
          ProjectionApplyResult.RequiresSnapshot -> {
            val paused = current.copy(syncState = ConsumerSyncState.GAP_DETECTED)
            mutableState.value = paused
            ChangeApplyResult.Rejected(RejectionReason.PROJECTION_REQUIRES_SNAPSHOT, paused)
          }
          is ProjectionApplyResult.Rejected -> {
            val outOfSync = current.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
            mutableState.value = outOfSync
            ChangeApplyResult.Rejected(RejectionReason.PROJECTION_REJECTED, outOfSync)
          }
        }
      }
      ChangeContinuity.Duplicate -> ChangeApplyResult.Duplicate(current)
      is ChangeContinuity.Gap -> {
        val paused = current.copy(syncState = ConsumerSyncState.GAP_DETECTED)
        mutableState.value = paused
        ChangeApplyResult.GapDetected(continuity.detail, paused)
      }
      ChangeContinuity.OutOfOrder -> ChangeApplyResult.OutOfOrder(current)
      ChangeContinuity.WrongDocument ->
        ChangeApplyResult.Rejected(RejectionReason.WRONG_DOCUMENT, current)
      ChangeContinuity.WrongGeneration ->
        ChangeApplyResult.Rejected(RejectionReason.WRONG_STREAM_GENERATION, current)
      ChangeContinuity.Paused ->
        ChangeApplyResult.Rejected(RejectionReason.CONSUMER_PAUSED, current)
    }
  }

  /**
   * Installs a recovery owner's already-validated snapshot cursor.
   *
   * Snapshot acquisition, revision validation and projection replacement must finish before this
   * method is called. The caller cannot install a state for a different logical document.
   */
  public suspend fun installValidatedSnapshot(snapshotState: ConsumerRevisionState) {
    mutex.withLock {
      require(snapshotState.documentId == mutableState.value.documentId) {
        "Cannot install a snapshot for a different document"
      }
      require(snapshotState.syncState == ConsumerSyncState.SYNCHRONIZED) {
        "Installed snapshot state must be synchronized"
      }
      val current = mutableState.value
      require(snapshotState.streamGeneration >= current.streamGeneration) {
        "Cannot install a snapshot from an older stream generation"
      }
      if (snapshotState.streamGeneration == current.streamGeneration) {
        require(snapshotState.revision >= current.revision) {
          "Cannot install a snapshot with an older document revision"
        }
        require(snapshotState.sequence >= current.sequence) {
          "Cannot install a snapshot with an older document sequence"
        }
      }
      mutableState.value = snapshotState
    }
  }
}
