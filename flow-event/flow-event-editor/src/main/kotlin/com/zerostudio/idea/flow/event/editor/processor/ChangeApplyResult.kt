package com.zerostudio.idea.flow.event.editor.processor

public sealed interface ChangeApplyResult {
  public data class Applied(val state: ConsumerRevisionState) : ChangeApplyResult
  public data class Duplicate(val state: ConsumerRevisionState) : ChangeApplyResult
  public data class GapDetected(val gap: DocumentChangeGap, val state: ConsumerRevisionState) : ChangeApplyResult
  public data class StreamGapDetected(
    val state: ConsumerRevisionState,
    val committedHeadRevision: com.zerostudio.idea.flow.event.editor.identity.DocumentRevision,
    val committedHeadSequence: com.zerostudio.idea.flow.event.editor.identity.DocumentSequence,
  ) : ChangeApplyResult
  public data class OutOfOrder(val state: ConsumerRevisionState) : ChangeApplyResult
  public data class Rejected(val reason: RejectionReason, val state: ConsumerRevisionState) : ChangeApplyResult
}

public enum class RejectionReason {
  WRONG_DOCUMENT,
  WRONG_STREAM_GENERATION,
  CONSUMER_PAUSED,
  PROJECTION_REQUIRES_SNAPSHOT,
  PROJECTION_REJECTED,
}
