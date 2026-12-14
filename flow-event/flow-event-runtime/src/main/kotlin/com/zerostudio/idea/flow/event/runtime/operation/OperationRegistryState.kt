package com.zerostudio.idea.flow.event.runtime.operation

/** Lifecycle of an operation registry owned by one domain. */
public enum class OperationRegistryState {
  OPEN,
  CLOSING,
  CLOSED,
}
