package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.editor.processor.ChangeApplyResult
import com.zerostudio.idea.flow.event.editor.processor.ConsumerSyncState
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import com.zerostudio.idea.flow.event.editor.processor.RejectionReason
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream

/**
 * Replays retained journal entries into a paused consumer projection.
 *
 * External payload bytes are verified by the consumer's ChangePayloadStore inside its applier.
 * The live stream collector must be cancelled before replay begins. After Replayed, the caller
 * creates a fresh stream registration from the processor cursor and starts a new collector.
 */
public class JournalReplayCoordinator(
  private val journal: DocumentChangeJournal,
  private val processor: DocumentChangeProcessor,
  private val stream: DocumentChangeStream,
) {
  /** Starts replay from the processor's current applied document cursor. */
  public suspend fun replayFromCurrentProcessorCursor(
    maxEntriesPerPage: Int = 512,
    maxBytesPerPage: Long = 2L * 1024L * 1024L,
    maxPages: Int = 8,
  ): JournalReplayOutcome {
    val current = processor.state.value
    val cursor =
      journal.cursorAt(current.revision, current.sequence)
        ?: return requireSnapshot(SnapshotRequiredReason.CURSOR_NOT_RETAINED)
    return replayToStreamHead(
      JournalReplayRequest(
        afterCursor = cursor,
        maxEntriesPerPage = maxEntriesPerPage,
        maxBytesPerPage = maxBytesPerPage,
        maxPages = maxPages,
      ),
    )
  }

  public suspend fun replayToStreamHead(request: JournalReplayRequest): JournalReplayOutcome {
    var cursor = request.afterCursor
    var appliedCount = 0

    repeat(request.maxPages) {
      when (
        val result =
          journal.replayAfter(
            cursor = cursor,
            maxEntries = request.maxEntriesPerPage,
            maxBytes = request.maxBytesPerPage,
          )
      ) {
        is JournalReplayResult.CursorExpired ->
          return requireSnapshot(SnapshotRequiredReason.RETENTION_EXPIRED)
        JournalReplayResult.CursorAheadOfJournal ->
          return requireSnapshot(SnapshotRequiredReason.JOURNAL_CURSOR_AHEAD)
        JournalReplayResult.JournalClosed ->
          return requireSnapshot(SnapshotRequiredReason.JOURNAL_CLOSED)
        JournalReplayResult.PageBudgetTooSmall ->
          return JournalReplayOutcome.PageBudgetTooSmall
        is JournalReplayResult.Page -> {
          val page = result.value
          if (page.entries.isEmpty()) {
            return completeIfAtHead(cursor, appliedCount)
          }

          for (entry in page.entries) {
            if (entry.cursor != cursor.next()) {
              return requireSnapshot(SnapshotRequiredReason.JOURNAL_CONTINUITY_LOST)
            }
            val streamHead = stream.state.value
            if (entry.change.sequence > streamHead.lastCommittedSequence) {
              return JournalReplayOutcome.AwaitingStreamCommit(cursor)
            }
            if (JournalIntegrity.compute(entry.change) != entry.integrity) {
              markSnapshotRequired()
              return JournalReplayOutcome.IntegrityFailure(entry.cursor)
            }

            when (val applied = processor.acceptFromJournal(entry.change)) {
              is ChangeApplyResult.Applied -> appliedCount++
              is ChangeApplyResult.Duplicate -> Unit
              is ChangeApplyResult.Rejected -> {
                if (applied.reason == RejectionReason.PROJECTION_REQUIRES_SNAPSHOT) {
                  return requireSnapshot(SnapshotRequiredReason.FULL_REPLACEMENT)
                }
                return requireSnapshot(SnapshotRequiredReason.CONSUMER_CONTINUITY_LOST)
              }
              else -> return requireSnapshot(SnapshotRequiredReason.CONSUMER_CONTINUITY_LOST)
            }
            cursor = entry.cursor
          }

          if (!page.hasMore) return completeIfAtHead(cursor, appliedCount)
        }
      }
    }

    // A page limit is not proof that the consumer reached the stream head. Keep it explicitly
    // paused so callers cannot mistake a partial replay for a synchronized projection.
    markSnapshotRequired()
    return JournalReplayOutcome.MoreAvailable(cursor, appliedCount)
  }

  private suspend fun completeIfAtHead(
    cursor: JournalCursor,
    appliedCount: Int,
  ): JournalReplayOutcome {
    val consumer = processor.state.value
    val head = stream.state.value
    if (
      consumer.syncState == ConsumerSyncState.SYNCHRONIZED &&
      consumer.documentId == head.documentId &&
      consumer.streamGeneration == head.streamGeneration &&
      consumer.revision == head.lastCommittedRevision &&
      consumer.sequence == head.lastCommittedSequence
    ) {
      processor.completeReplay(head.lastCommittedRevision, head.lastCommittedSequence)
      return JournalReplayOutcome.Replayed(cursor, appliedCount)
    }
    return requireSnapshot(SnapshotRequiredReason.JOURNAL_CONTINUITY_LOST)
  }

  private suspend fun requireSnapshot(reason: SnapshotRequiredReason): JournalReplayOutcome.NeedsSnapshot {
    markSnapshotRequired()
    return JournalReplayOutcome.NeedsSnapshot(reason)
  }

  private suspend fun markSnapshotRequired() {
    val head = stream.state.value
    val consumer = processor.state.value
    processor.markGapDetected(
      maxOf(head.lastCommittedRevision, consumer.revision),
      maxOf(head.lastCommittedSequence, consumer.sequence),
    )
  }
}
