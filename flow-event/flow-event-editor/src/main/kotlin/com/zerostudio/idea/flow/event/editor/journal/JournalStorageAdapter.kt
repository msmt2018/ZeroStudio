package com.zerostudio.idea.flow.event.editor.journal

/** Storage boundary for a future durable journal; adapters must commit a whole batch atomically. */
public interface JournalStorageAdapter {
  public suspend fun appendAtomically(entries: List<JournalEntry>): Boolean

  public suspend fun readAfter(
    cursor: JournalCursor,
    maxEntries: Int,
    maxBytes: Long,
  ): JournalReplayResult

  public suspend fun cursorAt(
    revision: com.zerostudio.idea.flow.event.editor.identity.DocumentRevision,
    sequence: com.zerostudio.idea.flow.event.editor.identity.DocumentSequence,
  ): JournalCursor?

  public suspend fun writeCheckpoint(checkpoint: JournalCheckpoint): Boolean

  public suspend fun retentionFloor(): JournalCursor
}
