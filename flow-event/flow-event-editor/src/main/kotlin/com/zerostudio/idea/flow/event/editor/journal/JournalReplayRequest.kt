package com.zerostudio.idea.flow.event.editor.journal

/** Bounded replay work request; callers may continue from the returned next cursor. */
public data class JournalReplayRequest(
  public val afterCursor: JournalCursor,
  public val maxEntriesPerPage: Int = 512,
  public val maxBytesPerPage: Long = 2L * 1024L * 1024L,
  public val maxPages: Int = 8,
) {
  init {
    require(maxEntriesPerPage > 0)
    require(maxBytesPerPage > 0L)
    require(maxPages > 0)
  }
}
