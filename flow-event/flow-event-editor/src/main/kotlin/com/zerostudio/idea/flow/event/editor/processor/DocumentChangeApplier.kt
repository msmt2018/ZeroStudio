package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Atomic projection boundary. Implementations must acquire bounded ChangePayloadStore leases and verify each complete external payload digest before applying. */
public fun interface DocumentChangeApplier {
  public suspend fun apply(change: DocumentChange): ProjectionApplyResult
}

public sealed interface ProjectionApplyResult {
  /** The complete transaction was applied atomically to the consumer projection. */
  public data object Applied : ProjectionApplyResult

  /** The projection cannot apply this representation without a fresh bounded snapshot. */
  public data object RequiresSnapshot : ProjectionApplyResult

  /** The projection rejected the transaction without changing its state. */
  public data class Rejected(val reason: String) : ProjectionApplyResult
}
