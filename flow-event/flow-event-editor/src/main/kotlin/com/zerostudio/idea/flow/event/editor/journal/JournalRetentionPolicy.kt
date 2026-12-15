package com.zerostudio.idea.flow.event.editor.journal

/** maxBytes bounds journal records and inline bytes; external payload storage has its own quota. */
public data class JournalRetentionPolicy(
  public val maxEntries: Int = 100_000,
  public val maxBytes: Long = 64L * 1024L * 1024L,
) {
  init {
    require(maxEntries > 0)
    require(maxBytes > 0L)
  }
}
