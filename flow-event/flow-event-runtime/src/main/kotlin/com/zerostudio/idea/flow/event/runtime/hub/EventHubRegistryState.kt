package com.zerostudio.idea.flow.event.runtime.hub

/** Lifecycle of an [EventHubRegistry]. */
public enum class EventHubRegistryState {
  OPEN,
  CLOSING,
  CLOSED,
}
