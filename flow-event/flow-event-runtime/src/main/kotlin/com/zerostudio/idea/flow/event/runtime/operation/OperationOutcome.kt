package com.zerostudio.idea.flow.event.runtime.operation

import com.zerostudio.idea.flow.event.contracts.common.FailureCode

/** Business outcome reported by the executor; the Runtime never infers success from events. */
public sealed interface OperationOutcome {
  public data object Completed : OperationOutcome

  public data class Failed(public val failureCode: FailureCode) : OperationOutcome

  public data object Cancelled : OperationOutcome

  public data class Partial(
    public val failureCode: FailureCode? = null,
  ) : OperationOutcome
}
