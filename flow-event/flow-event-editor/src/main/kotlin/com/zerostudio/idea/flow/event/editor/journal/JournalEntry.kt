package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.DocumentChange

public data class JournalEntry(
  public val cursor: JournalCursor,
  public val change: DocumentChange,
  public val estimatedByteSize: Long,
  public val integrity: JournalIntegrity,
) {
  init { require(estimatedByteSize > 0L) }
}
