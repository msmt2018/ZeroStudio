package com.zerostudio.idea.flow.event.runtime.operation

/** Observable lifecycle of a runtime-tracked business operation. */
public enum class OperationState {
  CREATED,
  QUEUED,
  RUNNING,
  PAUSED,
  CANCEL_REQUESTED,
  CANCELLED,
  COMPLETED,
  FAILED,
  PARTIAL,
}
