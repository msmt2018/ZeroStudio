package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.model.DocumentVersion

class RecoveryCleanupCoordinator(
  private val writer: RecoveryJournalWriter,
  private val checkpointStore: RecoveryCheckpointStore? = null,
  private val checkpointsForDocument: suspend () -> List<RecoveryCheckpoint> = { emptyList() },
) {
  suspend fun afterDurableSave(savedVersion: DocumentVersion, latestDocumentVersion: DocumentVersion) {
    require(savedVersion.value <= latestDocumentVersion.value)
    if (savedVersion == latestDocumentVersion) {
      val checkpoints = checkpointsForDocument()
      if (writer.clearIfVersion(savedVersion) && checkpointStore != null) {
        checkpoints.forEach { checkpointStore.delete(it) }
      }
    }
  }
}