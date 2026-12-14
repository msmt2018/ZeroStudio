package com.zerostudio.idea.flow.event.runtime.domain

/** Lifecycle of a scoped event domain. */
public enum class DomainState {
  OPEN,
  CLOSING,
  CLOSED,
}
