package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.external.ExternalChangeSourceRegistry
import com.zerostudio.idea.editor.document.io.provider.StorageProviderRegistry
import com.zerostudio.idea.editor.document.io.recovery.RecoveryDurabilityState
import com.zerostudio.idea.editor.document.io.recovery.RecoveryJournalWriter
import com.zerostudio.idea.editor.document.io.save.SaveOperationRegistry

data class DocumentIoRuntimeHealth(
  val registeredProviderIds: Set<String>,
  val activeOpenOperations: Int,
  val activeSaveTargets: Int,
  val activeExternalRegistrations: Int,
  val recovery: RecoveryDurabilityState,
  val lastProviderFailureCategory: String?,
) {
  init {
    require(activeOpenOperations >= 0 && activeSaveTargets >= 0 && activeExternalRegistrations >= 0)
    require(lastProviderFailureCategory == null || lastProviderFailureCategory.length <= 128)
  }

  val isDegraded: Boolean
    get() = recovery.degraded || recovery.hasUndurableWork || lastProviderFailureCategory != null

  companion object {
    fun snapshot(
      providers: StorageProviderRegistry,
      openOperationCount: Int,
      saveOperations: SaveOperationRegistry,
      externalSources: ExternalChangeSourceRegistry,
      recoveryWriter: RecoveryJournalWriter?,
      lastProviderFailureCategory: String? = null,
    ): DocumentIoRuntimeHealth {
      require(openOperationCount >= 0)
      return DocumentIoRuntimeHealth(
        registeredProviderIds = providers.providers().mapTo(sortedSetOf()) { it.id },
        activeOpenOperations = openOperationCount,
        activeSaveTargets = saveOperations.activeTargetCount(),
        activeExternalRegistrations = externalSources.registrationCount(),
        recovery = recoveryWriter?.durabilityState() ?: RecoveryDurabilityState.EMPTY,
        lastProviderFailureCategory = lastProviderFailureCategory,
      )
    }
  }
}