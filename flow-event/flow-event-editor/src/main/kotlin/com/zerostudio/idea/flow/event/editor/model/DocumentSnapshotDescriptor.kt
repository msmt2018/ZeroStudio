package com.zerostudio.idea.flow.event.editor.model

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration

/** Metadata for one immutable document snapshot lease. */
public data class DocumentSnapshotDescriptor(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  public val revision: DocumentRevision,
  public val sequence: DocumentSequence,
  public val byteLength: Long,
  public val lineCount: Long,
) {
  init {
    require(byteLength >= 0L) { "Snapshot byte length must be non-negative" }
    require(lineCount >= 0L) { "Snapshot line count must be non-negative" }
  }
}
