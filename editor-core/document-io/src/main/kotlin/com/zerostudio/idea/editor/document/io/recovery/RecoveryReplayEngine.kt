package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.EditorDocument

data class RecoveryReplayResult(
  val appliedRecords: Long,
  val recoveredVersion: Long,
  val stoppedReason: String?,
)

class RecoveryReplayEngine {
  suspend fun replay(store: RecoveryJournalStore, document: EditorDocument): RecoveryReplayResult {
    var applied = 0L
    var stopped: String? = null
    store.forEachRecord { record ->
      if (stopped != null) return@forEachRecord
      if (record.documentId != document.id) {
        stopped = "Journal document identity mismatch"
        return@forEachRecord
      }
      if (record.isFullReplacement) {
        stopped = "Full-replacement record requires checkpoint restoration: ${record.fullReplacementCheckpoint}"
        return@forEachRecord
      }
      if (document.version.value != record.baseVersion.value) {
        stopped = "Expected document version ${record.baseVersion.value}, found ${document.version.value}"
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
        is EditApplyResult.Applied -> applied++
        is EditApplyResult.VersionConflict -> stopped = "Version conflict during recovery replay"
        is EditApplyResult.Rejected -> stopped = "Recovery edit rejected: ${result.reason}"
        is EditApplyResult.Failed -> stopped = "Recovery edit failed: ${result.cause.message}"
      }
    }
    return RecoveryReplayResult(applied, document.version.value, stopped)
  }
}