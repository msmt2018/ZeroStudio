package com.zerostudio.idea.flow.event.contracts.common

/** Immutable progress counters; no percentage is inferred when total work is unknown. */
public data class ProgressSnapshot(
  public val completedUnits: Long,
  public val totalUnits: Long? = null,
) {
  init {
    require(completedUnits >= 0L) { "completedUnits must be non-negative" }
    require(totalUnits == null || totalUnits >= completedUnits) {
      "totalUnits must be greater than or equal to completedUnits"
    }
  }
}
