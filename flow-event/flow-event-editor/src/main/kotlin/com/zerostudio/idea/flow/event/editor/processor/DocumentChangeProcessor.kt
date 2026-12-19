package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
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
  private var minimumRecoveryRevision: DocumentRevision? = null
  private var minimumRecoverySequence: DocumentSequence? = null

  public val state: StateFlow<ConsumerRevisionState> = mutableState.asStateFlow()

  public suspend fun accept(change: DocumentChange): ChangeApplyResult =
    acceptInternal(change, allowGapRecovery = false)

  /** Applies a contiguous journal entry while the live stream collector is paused. */
  public suspend fun acceptFromJournal(change: DocumentChange): ChangeApplyResult =
    acceptInternal(change, allowGapRecovery = true)

  private suspend fun acceptInternal(
    change: DocumentChange,
    allowGapRecovery: Boolean,
  ): ChangeApplyResult = mutex.withLock {
    val current = mutableState.value
    when (
      val continuity =
        ChangeContinuityValidator.validate(current, change, allowGapRecovery)
    ) {
      ChangeContinuity.Contiguous -> {
        if (change.isFullReplacement) {
          requireRecoveryAtLeast(change)
          val paused = current.copy(syncState = ConsumerSyncState.GAP_DETECTED)
          mutableState.value = paused
          ChangeApplyResult.Rejected(RejectionReason.PROJECTION_REQUIRES_SNAPSHOT, paused)
        } else {
          val projectionResult =
            try {
              applier.apply(change)
            } catch (cancelled: CancellationException) {
              requireRecoveryAtLeast(change)
              mutableState.value = current.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
              throw cancelled
            } catch (failure: Exception) {
              requireRecoveryAtLeast(change)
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
              requireRecoveryAtLeast(change)
              val paused = current.copy(syncState = ConsumerSyncState.GAP_DETECTED)
              mutableState.value = paused
              ChangeApplyResult.Rejected(RejectionReason.PROJECTION_REQUIRES_SNAPSHOT, paused)
            }
            is ProjectionApplyResult.Rejected -> {
              requireRecoveryAtLeast(change)
              val outOfSync = current.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
              mutableState.value = outOfSync
              ChangeApplyResult.Rejected(RejectionReason.PROJECTION_REJECTED, outOfSync)
            }
          }
        }
      }
      ChangeContinuity.Duplicate -> ChangeApplyResult.Duplicate(current)
      is ChangeContinuity.Gap -> {
        requireRecoveryAtLeast(change)
        val paused = current.copy(syncState = ConsumerSyncState.GAP_DETECTED)
        mutableState.value = paused
        ChangeApplyResult.GapDetected(continuity.detail, paused)
      }
      ChangeContinuity.OutOfOrder -> ChangeApplyResult.OutOfOrder(current)
      ChangeContinuity.WrongDocument ->
        ChangeApplyResult.Rejected(RejectionReason.WRONG_DOCUMENT, current)
      ChangeContinuity.WrongGeneration ->
        ChangeApplyResult.Rejected(RejectionReason.WRONG_STREAM_GENERATION, current)
      ChangeContinuity.Paused -> {
        requireRecoveryAtLeast(change)
        ChangeApplyResult.Rejected(RejectionReason.CONSUMER_PAUSED, current)
      }
    }
  }

  /** Returns the exact minimum recovery cursor required by the latest observed gap. */
  public suspend fun recoveryRequirement(): DocumentRecoveryRequirement? = mutex.withLock {
    val revision = minimumRecoveryRevision ?: return@withLock null
    val sequence = minimumRecoverySequence ?: return@withLock null
    val current = mutableState.value
    DocumentRecoveryRequirement(
      documentId = current.documentId,
      streamGeneration = current.streamGeneration,
      lastAppliedRevision = current.revision,
      lastAppliedSequence = current.sequence,
      minimumRequiredRevision = revision,
      minimumRequiredSequence = sequence,
    )
  }

  /** Marks the consumer gap-paused through a known authoritative stream head. */
  public suspend fun markGapDetected(
    minimumRevision: DocumentRevision,
    minimumSequence: DocumentSequence,
  ) {
    mutex.withLock {
      val current = mutableState.value
      require(minimumRevision >= current.revision)
      require(minimumSequence >= current.sequence)
      val previousRevision = minimumRecoveryRevision
      val previousSequence = minimumRecoverySequence
      minimumRecoveryRevision =
        if (previousRevision == null) minimumRevision else maxOf(previousRevision, minimumRevision)
      minimumRecoverySequence =
        if (previousSequence == null) minimumSequence else maxOf(previousSequence, minimumSequence)
      mutableState.value =
        current.copy(
          syncState =
            if (current.syncState == ConsumerSyncState.OUT_OF_SYNC) {
              ConsumerSyncState.OUT_OF_SYNC
            } else {
              ConsumerSyncState.GAP_DETECTED
            },
        )
    }
  }

  /** Validates a candidate snapshot without mutating the consumer cursor. */
  public suspend fun validateSnapshot(snapshotState: ConsumerRevisionState) {
    mutex.withLock {
      validateSnapshotState(mutableState.value, snapshotState)
    }
  }

  /** Marks the projection OUT_OF_SYNC after a partially completed recovery handoff. */
  public suspend fun markOutOfSync() {
    mutex.withLock {
      mutableState.value = mutableState.value.copy(syncState = ConsumerSyncState.OUT_OF_SYNC)
    }
  }

  /** Completes a journal replay only when the consumer exactly reaches the stream head. */
  public suspend fun completeReplay(
    expectedRevision: DocumentRevision,
    expectedSequence: DocumentSequence,
  ) {
    mutex.withLock {
      val current = mutableState.value
      require(current.syncState == ConsumerSyncState.SYNCHRONIZED)
      require(current.revision == expectedRevision && current.sequence == expectedSequence) {
        "Journal replay did not reach the expected stream head"
      }
      minimumRecoveryRevision = null
      minimumRecoverySequence = null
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
      validateSnapshotState(mutableState.value, snapshotState)
      mutableState.value = snapshotState
      minimumRecoveryRevision = null
      minimumRecoverySequence = null
    }
  }

  private fun validateSnapshotState(
    current: ConsumerRevisionState,
    snapshotState: ConsumerRevisionState,
  ) {
    require(snapshotState.documentId == current.documentId) {
      "Cannot install a snapshot for a different document"
    }
    require(snapshotState.syncState == ConsumerSyncState.SYNCHRONIZED) {
      "Installed snapshot state must be synchronized"
    }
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
      minimumRecoveryRevision?.let { minimum ->
        require(snapshotState.revision >= minimum) {
          "Snapshot revision does not cover the detected gap"
        }
      }
      minimumRecoverySequence?.let { minimum ->
        require(snapshotState.sequence >= minimum) {
          "Snapshot sequence does not cover the detected gap"
        }
      }
    }
  }

  private fun requireRecoveryAtLeast(change: DocumentChange) {
    val currentRevision = minimumRecoveryRevision
    if (currentRevision == null || change.afterRevision > currentRevision) {
      minimumRecoveryRevision = change.afterRevision
    }
    val currentSequence = minimumRecoverySequence
    if (currentSequence == null || change.sequence > currentSequence) {
      minimumRecoverySequence = change.sequence
    }
  }
}
