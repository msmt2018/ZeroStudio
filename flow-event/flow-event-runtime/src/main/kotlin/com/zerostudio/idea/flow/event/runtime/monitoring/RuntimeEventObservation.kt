package com.zerostudio.idea.flow.event.runtime.monitoring

import com.zerostudio.idea.flow.event.core.scope.EventScopeType

/**
 * Payload-free observation emitted after a Runtime operation.
 *
 * Topic IDs and scope types are routing metadata only. Scope instance IDs, event payloads,
 * correlation IDs, exception messages and Throwable instances are deliberately excluded.
 */
private const val MAX_TOPIC_ID_LENGTH = 256

public data class RuntimeEventObservation(
  public val kind: RuntimeEventKind,
  public val durationNanos: Long,
  public val succeeded: Boolean,
  public val failureKind: RuntimeEventFailureKind? = null,
  public val topicId: String? = null,
  public val scopeType: EventScopeType? = null,
  public val observedAtNanos: Long = System.nanoTime(),
) {
  init {
    require(durationNanos >= 0L) { "durationNanos must be non-negative" }
    require(topicId == null || (topicId.isNotBlank() && topicId.length <= MAX_TOPIC_ID_LENGTH &&
      topicId.none { Character.isISOControl(it) })) {
      "topicId must be non-blank, at most 256 characters and contain no control characters"
    }
    require(succeeded == (failureKind == null)) {
      "failureKind must be present exactly when the operation failed"
    }
  }
}
