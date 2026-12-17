package com.zerostudio.idea.flow.event.editor.journal

import java.util.Collections

public sealed interface JournalReplayResult {
  public data class Page(val value: JournalReplayPage) : JournalReplayResult
  public data class CursorExpired(val retentionFloor: JournalCursor) : JournalReplayResult
  public data object PageBudgetTooSmall : JournalReplayResult
  public data object CursorAheadOfJournal : JournalReplayResult
  public data object JournalClosed : JournalReplayResult
}

public class JournalReplayPage(
  entries: List<JournalEntry>,
  public val nextCursor: JournalCursor,
  public val hasMore: Boolean,
  public val retentionFloor: JournalCursor,
) {
  public val entries: List<JournalEntry> =
    Collections.unmodifiableList(ArrayList(entries))

  init {
    require(this.entries.isNotEmpty() || !hasMore)
    for (index in 1 until this.entries.size) {
      require(this.entries[index].cursor == this.entries[index - 1].cursor.next()) {
        "Journal replay page must be cursor-contiguous"
      }
    }
    require(this.entries.lastOrNull()?.cursor?.let { it == nextCursor } ?: true)
  }
}
