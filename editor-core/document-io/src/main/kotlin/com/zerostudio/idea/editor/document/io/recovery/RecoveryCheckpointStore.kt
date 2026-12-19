package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata

interface RecoveryCheckpointStore {
  suspend fun write(
    snapshot: DocumentSnapshot,
    metadata: DocumentInitialMetadata,
    journalSequence: Long,
  ): RecoveryCheckpoint
  suspend fun openContent(checkpoint: RecoveryCheckpoint): java.io.InputStream
  suspend fun delete(checkpoint: RecoveryCheckpoint)
}