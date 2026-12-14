package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.model.DocumentChange

public sealed interface ChangeContinuity {
  public data object Contiguous : ChangeContinuity
  public data object Duplicate : ChangeContinuity
  public data class Gap(val detail: DocumentChangeGap) : ChangeContinuity
  public data object OutOfOrder : ChangeContinuity
  public data object WrongDocument : ChangeContinuity
  public data object WrongGeneration : ChangeContinuity
  public data object Paused : ChangeContinuity
}

/** Validates document identity, generation, revision and sequence before projection mutation. */
public object ChangeContinuityValidator {
  public fun validate(
    current: ConsumerRevisionState,
    incoming: DocumentChange,
    allowGapRecovery: Boolean = false,
  ): ChangeContinuity {
    if (incoming.documentId != current.documentId) return ChangeContinuity.WrongDocument
    if (incoming.streamGeneration != current.streamGeneration) return ChangeContinuity.WrongGeneration
    if (
      current.syncState != ConsumerSyncState.SYNCHRONIZED &&
      !(allowGapRecovery && current.syncState == ConsumerSyncState.GAP_DETECTED)
    ) return ChangeContinuity.Paused
    if (DuplicateChangeGuard.isExactLastDuplicate(current, incoming)) return ChangeContinuity.Duplicate
    if (incoming.sequence <= current.sequence) return ChangeContinuity.OutOfOrder

    if (incoming.sequence != current.sequence.next() || incoming.beforeRevision != current.revision) {
      return ChangeContinuity.Gap(RevisionGapDetector.detect(current, incoming))
    }
    return ChangeContinuity.Contiguous
  }
}
