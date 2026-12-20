package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.recovery.RecoveryDurabilityState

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
}