package com.zerostudio.idea.flow.event.runtime.operation

import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot

/** Immutable current view of one operation's coordination state. */
public data class OperationSnapshot(
  public val id: OperationId,
  public val state: OperationState,
  public val progress: ProgressSnapshot? = null,
  public val outcome: OperationOutcome? = null,
) {
  init {
    require((state in TERMINAL_STATES) == (outcome != null)) {
      "A terminal outcome must be present exactly for terminal operation states"
    }
    require(
      when (outcome) {
        OperationOutcome.Completed -> state == OperationState.COMPLETED
        is OperationOutcome.Failed -> state == OperationState.FAILED
        OperationOutcome.Cancelled -> state == OperationState.CANCELLED
        is OperationOutcome.Partial -> state == OperationState.PARTIAL
        null -> true
      },
    ) {
      "Operation state must match its terminal outcome"
    }
  }

  public companion object {
    private val TERMINAL_STATES = setOf(
      OperationState.CANCELLED,
      OperationState.COMPLETED,
      OperationState.FAILED,
      OperationState.PARTIAL,
    )
  }
}
