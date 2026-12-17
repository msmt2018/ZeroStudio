package com.zerostudio.idea.flow.event.runtime.monitoring

/** Fixed-cardinality admission outcomes for publish operations; no rejection text or subscriber IDs are retained. */
public enum class RuntimeEventDeliveryOutcome {
  ACCEPTED,
  PARTIALLY_ACCEPTED,
  NO_SUBSCRIBERS,
  REJECTED,
}
