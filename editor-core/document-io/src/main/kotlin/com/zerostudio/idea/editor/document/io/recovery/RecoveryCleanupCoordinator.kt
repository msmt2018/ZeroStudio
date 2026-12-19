package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.model.DocumentVersion

class RecoveryCleanupCoordinator(
  private val journalStore: RecoveryJournalStore,
) {
  suspend fun afterDurableSave(savedVersion: DocumentVersion, latestDocumentVersion: DocumentVersion) {
    require(savedVersion.value <= latestDocumentVersion.value)
    if (savedVersion == latestDocumentVersion) {
      journalStore.delete()
    }
  }
}