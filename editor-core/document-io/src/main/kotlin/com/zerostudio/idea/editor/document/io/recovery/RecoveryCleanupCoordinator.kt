package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.model.DocumentVersion

class RecoveryCleanupCoordinator(
  private val journalStore: RecoveryJournalStore,
  private val checkpointStore: RecoveryCheckpointStore? = null,
  private val checkpointsForDocument: suspend () -> List<RecoveryCheckpoint> = { emptyList() },
) {
  suspend fun afterDurableSave(savedVersion: DocumentVersion, latestDocumentVersion: DocumentVersion) {
    require(savedVersion.value <= latestDocumentVersion.value)
    if (savedVersion == latestDocumentVersion) {
      val checkpoints = checkpointsForDocument()
      if (checkpointStore != null) checkpoints.forEach { checkpointStore.delete(it) }
      journalStore.delete()
    }
  }
}