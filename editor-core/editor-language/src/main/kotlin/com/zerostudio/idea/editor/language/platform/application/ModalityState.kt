package com.zerostudio.idea.editor.language.platform.application

/**
 * Host-neutral UI modality token. The Android host maps this token to its own serialized UI
 * scheduler; this API intentionally has no Swing or IntelliJ application dependency.
 */
data class ModalityState(val id: String, val isModal: Boolean = false) {
  init { require(id.isNotBlank()) { "Modality id must not be blank" } }
  companion object {
    @JvmField val NON_MODAL = ModalityState("non-modal")
    @JvmField val DEFAULT = NON_MODAL
    @JvmStatic fun defaultModalityState(): ModalityState = DEFAULT
  }
}

/** Execution/locking bridge supplied by the ZeroStudio host runtime. */
interface PsiExecutionScheduler {
  fun isDispatchThread(): Boolean
  fun isWriteActionActive(): Boolean
  fun executeOnDispatchThread(modalityState: ModalityState, action: () -> Unit)
  fun executeBackground(action: () -> Unit)
  fun <T> computeReadAction(computation: () -> T): T
  fun <T> computeWriteSafeAction(computation: () -> T): T
}
