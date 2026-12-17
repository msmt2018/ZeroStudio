package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Operational bounds for opt-in application diagnostics sampling.
 *
 * A 30-second minimum cadence prevents a consumer from turning diagnostics into a tight polling
 * loop. The default is deliberately slower (one minute) and starts after one full interval.
 */
public data class DiagnosticsSamplingPolicy(
  public val intervalMillis: Long = DEFAULT_INTERVAL_MILLIS,
  public val initialDelayMillis: Long = intervalMillis,
  public val maxScopeCount: Int = DEFAULT_MAX_SCOPE_COUNT,
) {
  init {
    require(intervalMillis in MIN_INTERVAL_MILLIS..MAX_INTERVAL_MILLIS) {
      "intervalMillis must be between $MIN_INTERVAL_MILLIS and $MAX_INTERVAL_MILLIS"
    }
    require(initialDelayMillis in 0L..intervalMillis) {
      "initialDelayMillis must be between zero and intervalMillis"
    }
    require(maxScopeCount in 1..MAX_SCOPE_COUNT) {
      "maxScopeCount must be between 1 and $MAX_SCOPE_COUNT"
    }
  }

  public companion object {
    public const val MIN_INTERVAL_MILLIS: Long = 30_000L
    public const val DEFAULT_INTERVAL_MILLIS: Long = 60_000L
    public const val MAX_INTERVAL_MILLIS: Long = 86_400_000L
    public const val DEFAULT_MAX_SCOPE_COUNT: Int = 64
    public const val MAX_SCOPE_COUNT: Int = 256
  }
}
