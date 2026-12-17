package com.zerostudio.idea.flow.event.editor.journal

public sealed interface JournalAppendResult {
  public data class Appended(
    public val firstCursor: JournalCursor,
    public val lastCursor: JournalCursor,
  ) : JournalAppendResult

  public data class Rejected(public val reason: JournalAppendRejection) : JournalAppendResult
}

public enum class JournalAppendRejection {
  JOURNAL_CLOSED,
  JOURNAL_OUT_OF_SYNC,
  JOURNAL_STORAGE_FAILURE,
  WRONG_DOCUMENT,
  WRONG_STREAM_GENERATION,
  REVISION_GAP,
  SEQUENCE_GAP,
  ENTRY_EXCEEDS_BYTE_BUDGET,
  BATCH_EXCEEDS_RETENTION_LIMIT,
  PAYLOAD_UNAVAILABLE,
  CURSOR_EXHAUSTED,
}
