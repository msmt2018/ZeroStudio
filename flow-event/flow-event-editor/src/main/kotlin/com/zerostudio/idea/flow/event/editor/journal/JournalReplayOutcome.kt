package com.zerostudio.idea.flow.event.editor.journal

public sealed interface JournalReplayOutcome {
  public data class Replayed(
    public val lastCursor: JournalCursor,
    public val appliedTransactionCount: Int,
  ) : JournalReplayOutcome

  public data class MoreAvailable(
    public val nextCursor: JournalCursor,
    public val appliedTransactionCount: Int,
  ) : JournalReplayOutcome

  public data class AwaitingStreamCommit(
    public val nextCursor: JournalCursor,
  ) : JournalReplayOutcome

  public data class NeedsSnapshot(
    public val reason: SnapshotRequiredReason,
  ) : JournalReplayOutcome

  public data class IntegrityFailure(
    public val cursor: JournalCursor,
  ) : JournalReplayOutcome

  public data object PageBudgetTooSmall : JournalReplayOutcome
}

public enum class SnapshotRequiredReason {
  RETENTION_EXPIRED,
  CURSOR_NOT_RETAINED,
  JOURNAL_CURSOR_AHEAD,
  JOURNAL_CLOSED,
  JOURNAL_CONTINUITY_LOST,
  CONSUMER_CONTINUITY_LOST,
  FULL_REPLACEMENT,
}
