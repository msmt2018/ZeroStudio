package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Fixed-cardinality admission outcomes for publish operations.
 *
 * These values describe admission across matching partitions, not downstream processing or
 * business completion. No rejection text, subscriber IDs or event payloads are retained.
 */
public enum class RuntimeEventDeliveryOutcome {
  ACCEPTED,
  PARTIALLY_ACCEPTED,
  NO_SUBSCRIBERS,
  REJECTED,
}
