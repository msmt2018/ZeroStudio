package com.zerostudio.idea.flow.event.editor.journal

/**
 * Storage boundary for a future durable journal. Implementations must commit a whole batch
 * atomically and pin every referenced external payload until the corresponding journal entry is
 * evicted; eviction must release those payload pins. Journal record quotas do not include payload bytes.
 */
public interface JournalStorageAdapter {
  /** Atomically append records and retain every ChangePayloadReference they contain. */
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
