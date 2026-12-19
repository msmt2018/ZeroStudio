package com.zerostudio.idea.flow.event.runtime.request

/** Lifecycle of a domain-owned pending request registry. */
public enum class RequestRegistryState {
  OPEN,
  CLOSING,
  CLOSED,
}
