package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState

public sealed interface ResyncResult {
  public data class Synchronized(
    public val state: ConsumerRevisionState,
    public val descriptor: com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor,
  ) : ResyncResult

  public data class Rejected(public val reason: ResyncRejectionReason) : ResyncResult

  public enum class ResyncRejectionReason {
    SNAPSHOT_UNAVAILABLE,
    WRONG_DOCUMENT,
    STALE_GENERATION,
    STALE_REVISION,
    STALE_SEQUENCE,
    INSTALLATION_REJECTED,
    TIMEOUT,
    RECOVERY_FAILED,
  }
}
