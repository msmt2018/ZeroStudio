package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch

public enum class JournalDurability { VOLATILE, DURABLE }

/** Cursor-addressable journal SPI; durability is supplied only by a crash-consistent storage adapter. */
public interface DocumentChangeJournal : AutoCloseable {
  public val durability: JournalDurability

  public suspend fun append(batch: DocumentChangeBatch): JournalAppendResult

  public suspend fun replayAfter(
    cursor: JournalCursor,
    maxEntries: Int,
    maxBytes: Long,
  ): JournalReplayResult

  /** Resolves an applied document cursor to its journal cursor while it remains retained. */
  public suspend fun cursorAt(
    revision: com.zerostudio.idea.flow.event.editor.identity.DocumentRevision,
    sequence: com.zerostudio.idea.flow.event.editor.identity.DocumentSequence,
  ): JournalCursor?

  public suspend fun createCheckpoint(checkpoint: JournalCheckpoint): Boolean

  public suspend fun latestCheckpoint(): JournalCheckpoint?

  public suspend fun retentionFloor(): JournalCursor

  override fun close()
}
