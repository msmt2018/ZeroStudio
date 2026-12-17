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
  /** True when the operation returned without throwing; delivery admission is tracked separately. */
  public val succeeded: Boolean,
  public val failureKind: RuntimeEventFailureKind? = null,
  public val topicId: String? = null,
  public val scopeType: EventScopeType? = null,
  /** Process-local monotonic timestamp; not a wall-clock time or cross-process ordering token. */
  public val observedAtNanos: Long = System.nanoTime(),
  /** Admission outcome for publish operations; independent of whether the call threw. */
  public val deliveryOutcome: RuntimeEventDeliveryOutcome? = null,
) {
  init {
    require(durationNanos >= 0L) { "durationNanos must be non-negative" }
    require(topicId == null || (topicId.isNotBlank() && topicId.length <= MAX_TOPIC_ID_LENGTH &&
      topicId.none { Character.isISOControl(it) })) {
      "topicId must be non-blank, at most 256 characters and contain no control characters"
    }
    require(deliveryOutcome == null || kind == RuntimeEventKind.PUBLISH || kind == RuntimeEventKind.TRY_PUBLISH) {
      "deliveryOutcome is valid only for publish observations"
    }
    require(succeeded == (failureKind == null)) {
      "failureKind tracks thrown operation failures; delivery admission is represented separately"
    }
  }
}
