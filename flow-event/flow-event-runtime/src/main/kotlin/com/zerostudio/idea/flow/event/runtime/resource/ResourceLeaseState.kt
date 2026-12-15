package com.zerostudio.idea.flow.event.runtime.resource

/** Observable lifecycle of a runtime-owned external resource. */
public enum class ResourceLeaseState {
  ACTIVE,
  RELEASING,
  RELEASED,
  UNAVAILABLE,
}
