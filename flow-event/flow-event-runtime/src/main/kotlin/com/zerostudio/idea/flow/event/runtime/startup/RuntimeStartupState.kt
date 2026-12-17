package com.zerostudio.idea.flow.event.runtime.startup

/** Lifecycle of a one-shot runtime startup transaction. */
public enum class RuntimeStartupState {
  NEW,
  STARTING,
  STARTED,
  ROLLING_BACK,
  ROLLED_BACK,
  ROLLBACK_FAILED,
  CANCELLED,
}
