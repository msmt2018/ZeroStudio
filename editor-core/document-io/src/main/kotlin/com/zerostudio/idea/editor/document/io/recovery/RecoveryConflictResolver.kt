package com.zerostudio.idea.editor.document.io.recovery

enum class RecoveryConflictChoice { KEEP_SOURCE, RESTORE_AS_COPY, MERGE, DISCARD_RECOVERY }

data class RecoveryConflict(
  val journalBaseRevision: String?,
  val currentSourceRevision: String?,
  val recoveredVersion: Long,
)

class RecoveryConflictResolver {
  fun requiresResolution(conflict: RecoveryConflict): Boolean =
    conflict.journalBaseRevision != null && conflict.currentSourceRevision != null &&
      conflict.journalBaseRevision != conflict.currentSourceRevision

  fun validate(conflict: RecoveryConflict, choice: RecoveryConflictChoice) {
    require(conflict.recoveredVersion >= 0L)
    require(!requiresResolution(conflict) || choice in RecoveryConflictChoice.entries) 
  }
}