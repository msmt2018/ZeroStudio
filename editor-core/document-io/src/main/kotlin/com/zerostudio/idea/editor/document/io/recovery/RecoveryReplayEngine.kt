package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument

data class RecoveryReplayResult(
  val appliedRecords: Long,
  val recoveredVersion: Long,
  val stoppedReason: String?,
)

class RecoveryReplayEngine(
  private val checkpointStore: RecoveryCheckpointStore? = null,
  private val restoreCheckpoint: suspend (EditorDocument, RecoveryCheckpoint) -> Boolean = { _, _ -> false },
  private val integrityValidator: RecoveryIntegrityValidator = RecoveryIntegrityValidator(),
) {
  suspend fun replay(store: RecoveryJournalStore, document: EditorDocument): RecoveryReplayResult {
    val integrity = integrityValidator.validate(store)
    var applied = 0L
    var visited = 0L
    var stopped: String? = null
    try {
      store.forEachRecord { record ->
        if (visited >= integrity.validRecordCount) throw StopReplay()
        visited++
        if (stopped != null) return@forEachRecord
        if (record.documentId != document.id) {
          stopped = "Journal document identity mismatch"
          return@forEachRecord
        }
        if (document.version.value != record.baseVersion.value) {
          stopped = "Expected document version ${record.baseVersion.value}, found ${document.version.value}"
          return@forEachRecord
        }
        if (record.isFullReplacement) {
          val checkpoints = checkpointStore
          val path = record.fullReplacementCheckpoint
          if (checkpoints == null || path == null) {
            stopped = "Full-replacement checkpoint store is unavailable"
            return@forEachRecord
          }
          val checkpoint = checkpoints.readMetadata(path)
          if (checkpoint == null || checkpoint.documentId != document.id || checkpoint.documentVersion != record.resultVersion) {
            stopped = "Full-replacement checkpoint metadata is invalid"
            return@forEachRecord
          }
          if (!checkpoints.verify(checkpoint)) {
            stopped = "Full-replacement checkpoint checksum failed"
            return@forEachRecord
          }
          if (!restoreCheckpoint(document, checkpoint)) {
            stopped = "Host rejected full-replacement checkpoint restoration"
            return@forEachRecord
          }
          if (document.version != record.resultVersion) {
            stopped = "Host restored checkpoint at an unexpected document version"
            return@forEachRecord
          }
          applied++
          return@forEachRecord
        }
        when (val result = document.apply(
          EditTransaction(
            expectedVersion = record.baseVersion,
            edits = record.edits,
            origin = record.origin,
            transactionId = record.transactionId,
          ),
        )) {
          is EditApplyResult.Applied -> {
            if (result.change.newVersion != record.resultVersion) {
              stopped = "Replay produced an unexpected document version"
            } else {
              applied++
            }
          }
          is EditApplyResult.VersionConflict -> stopped = "Version conflict during recovery replay"
          is EditApplyResult.Rejected -> stopped = "Recovery edit rejected: ${result.reason}"
          is EditApplyResult.Failed -> stopped = "Recovery edit failed: ${result.cause.message}"
        }
      }
    } catch (_: StopReplay) {
      Unit
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
      throw cancelled
    } catch (failure: Throwable) {
      stopped = stopped ?: "Recovery replay stopped: ${failure.message}"
    }
    if (stopped == null && integrity.failure != null) {
      stopped = "Recovery journal integrity failure: ${integrity.failure}"
    }
    return RecoveryReplayResult(applied, document.version.value, stopped)
  }

  private class StopReplay : RuntimeException()
}