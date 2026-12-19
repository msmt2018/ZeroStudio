package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Process-local retention limits for exported diagnostics snapshots.
 *
 * This policy intentionally describes an in-memory sink only. It does not authorize disk,
 * network, crash-reporting or cross-process persistence.
 */
public data class DiagnosticsRetentionPolicy(
  public val maxSnapshots: Int = DEFAULT_MAX_SNAPSHOTS,
  public val maxAgeNanos: Long = DEFAULT_MAX_AGE_NANOS,
) {
  init {
    require(maxSnapshots in 1..MAX_SNAPSHOTS) {
      "maxSnapshots must be between 1 and $MAX_SNAPSHOTS"
    }
    require(maxAgeNanos in 1L..(Long.MAX_VALUE / 2L)) {
      "maxAgeNanos must be positive and less than half the monotonic counter range"
    }
  }

  public companion object {
    public const val DEFAULT_MAX_SNAPSHOTS: Int = 12
    public const val MAX_SNAPSHOTS: Int = 256
    public const val DEFAULT_MAX_AGE_NANOS: Long = 3_600_000_000_000L
  }
}
