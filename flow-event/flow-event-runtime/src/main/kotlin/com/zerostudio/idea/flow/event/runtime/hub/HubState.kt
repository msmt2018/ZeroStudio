package com.zerostudio.idea.flow.event.runtime.hub

/** Lifecycle of a runtime hub and the domains it may create. */
public enum class HubState {
  OPEN,
  CLOSING,
  CLOSED,
}
