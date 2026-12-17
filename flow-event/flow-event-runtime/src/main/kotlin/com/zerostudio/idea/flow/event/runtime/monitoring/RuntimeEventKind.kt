package com.zerostudio.idea.flow.event.runtime.monitoring

/** Fixed-cardinality operation dimensions for Runtime observations. */
public enum class RuntimeEventKind {
  DOMAIN_CREATED,
  PUBLISH,
  TRY_PUBLISH,
  SUBSCRIBE,
  RESOURCE_LEASE_REGISTERED,
  OPERATION_REGISTERED,
  REQUEST_OPENED,
  DOMAIN_CLOSED,
  HUB_CLOSED,
}
