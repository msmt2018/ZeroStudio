package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor

public data class JournalCheckpoint(
  public val cursor: JournalCursor,
  public val snapshot: DocumentSnapshotDescriptor,
  public val integrity: JournalIntegrity,
)
