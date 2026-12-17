package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Fixed-cardinality operation dimensions for Runtime observations.
 *
 * Entries are intentionally independent of topic IDs, scope instance IDs and business payloads.
 * Adding a new entry changes the bounded metric dimension set and requires a source-map update.
 */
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
