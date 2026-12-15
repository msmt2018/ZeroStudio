package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.model.DocumentChange

public enum class RevisionGapKind {
  SEQUENCE_GAP,
  REVISION_GAP,
  SEQUENCE_AND_REVISION_GAP,
}

public data class DocumentChangeGap(
  public val expectedSequence: DocumentSequence,
  public val actualSequence: DocumentSequence,
  public val expectedRevision: DocumentRevision,
  public val actualBaseRevision: DocumentRevision,
  public val kind: RevisionGapKind,
)

/** Describes continuity loss without mutating consumer state or attempting an implicit rebase. */
public object RevisionGapDetector {
  public fun detect(
    current: ConsumerRevisionState,
    incoming: DocumentChange,
  ): DocumentChangeGap {
    val sequenceGap = incoming.sequence != current.sequence.next()
    val revisionGap = incoming.beforeRevision != current.revision
    val kind =
      when {
        sequenceGap && revisionGap -> RevisionGapKind.SEQUENCE_AND_REVISION_GAP
        sequenceGap -> RevisionGapKind.SEQUENCE_GAP
        else -> RevisionGapKind.REVISION_GAP
      }
    return DocumentChangeGap(
      expectedSequence = current.sequence.next(),
      actualSequence = incoming.sequence,
      expectedRevision = current.revision,
      actualBaseRevision = incoming.beforeRevision,
      kind = kind,
    )
  }
}
