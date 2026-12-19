package com.zerostudio.idea.flow.event.runtime.scope

/** Lifecycle of a typed scope manager and the child domains it owns. */
public enum class ScopeManagerState {
  OPEN,
  CLOSING,
  CLOSED,
}
