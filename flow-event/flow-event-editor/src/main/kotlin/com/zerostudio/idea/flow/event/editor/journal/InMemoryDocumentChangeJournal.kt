package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.ArrayDeque

/**
 * Bounded process-local journal. It is volatile and must never be advertised as durable.
 * Appends validate the complete batch before mutating the journal, preserving batch atomicity.
 */
public class InMemoryDocumentChangeJournal(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  initialRevision: DocumentRevision,
  initialSequence: DocumentSequence,
  public val retentionPolicy: JournalRetentionPolicy = JournalRetentionPolicy(),
) : DocumentChangeJournal {
  private val mutex = Mutex()
  private val entries = ArrayDeque<JournalEntry>()
  private var nextCursor = JournalCursor.Initial.next()
  private var latestRevision = initialRevision
  private var latestSequence = initialSequence
  private var removedThrough = JournalCursor.Initial
  private var retainedBytes = 0L
  private var checkpoint: JournalCheckpoint? = null
  private var closed = false

  override suspend fun append(batch: DocumentChangeBatch): JournalAppendResult = mutex.withLock {
    if (closed) return@withLock JournalAppendResult.Rejected(JournalAppendRejection.JOURNAL_CLOSED)
    val first = batch.changes.first()
    if (first.documentId != documentId) {
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.WRONG_DOCUMENT)
    }
    if (first.streamGeneration != streamGeneration) {
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.WRONG_STREAM_GENERATION)
    }
    if (first.beforeRevision != latestRevision) {
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.REVISION_GAP)
    }
    if (first.sequence != latestSequence.next()) {
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.SEQUENCE_GAP)
    }

    var cursor = nextCursor
    var revision = latestRevision
    var sequence = latestSequence
    var batchBytes = 0L
    val pending = ArrayList<JournalEntry>(batch.changes.size)
    for (change in batch.changes) {
      if (cursor.value == Long.MAX_VALUE) {
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.CURSOR_EXHAUSTED)
      }
      if (change.beforeRevision != revision) {
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.REVISION_GAP)
      }
      if (change.sequence != sequence.next()) {
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.SEQUENCE_GAP)
      }
      val estimated = estimateBytes(change)
      if (estimated > retentionPolicy.maxBytes) {
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.ENTRY_EXCEEDS_BYTE_BUDGET)
      }
      batchBytes = Math.addExact(batchBytes, estimated)
      pending += JournalEntry(cursor, change, estimated, JournalIntegrity.compute(change))
      revision = change.afterRevision
      sequence = change.sequence
      cursor = cursor.next()
    }

    val firstCursor = pending.first().cursor
    val lastCursor = pending.last().cursor
    pending.forEach {
      entries.addLast(it)
      retainedBytes = Math.addExact(retainedBytes, it.estimatedByteSize)
    }
    latestRevision = revision
    latestSequence = sequence
    nextCursor = cursor
    trimRetention()
    JournalAppendResult.Appended(firstCursor, lastCursor)
  }

  override suspend fun replayAfter(
    cursor: JournalCursor,
    maxEntries: Int,
    maxBytes: Long,
  ): JournalReplayResult = mutex.withLock {
    require(maxEntries > 0)
    require(maxBytes > 0L)
    if (cursor < removedThrough) {
      return@withLock JournalReplayResult.CursorExpired(removedThrough)
    }
    val latestCursor = JournalCursor(nextCursor.value - 1L)
    if (cursor > latestCursor) return@withLock JournalReplayResult.CursorAheadOfJournal

    val page = ArrayList<JournalEntry>()
    var pageBytes = 0L
    for (entry in entries) {
      if (entry.cursor <= cursor) continue
      if (page.size >= maxEntries) break
      if (page.isEmpty() && entry.estimatedByteSize > maxBytes) {
        return@withLock JournalReplayResult.PageBudgetTooSmall
      }
      if (pageBytes + entry.estimatedByteSize > maxBytes) break
      page += entry
      pageBytes += entry.estimatedByteSize
    }
    val hasMore = entries.any { it.cursor > (page.lastOrNull()?.cursor ?: cursor) }
    JournalReplayResult.Page(
      JournalReplayPage(
        entries = page,
        nextCursor = page.lastOrNull()?.cursor ?: cursor,
        hasMore = hasMore,
        retentionFloor = removedThrough,
      ),
    )
  }

  override suspend fun createCheckpoint(checkpoint: JournalCheckpoint): Boolean = mutex.withLock {
    if (closed) return@withLock false
    val descriptor = checkpoint.snapshot
    if (descriptor.documentId != documentId || descriptor.streamGeneration != streamGeneration) {
      return@withLock false
    }
    val latestCursor = JournalCursor(nextCursor.value - 1L)
    if (checkpoint.cursor > latestCursor || checkpoint.cursor < removedThrough) return@withLock false

    val position =
      if (checkpoint.cursor == JournalCursor.Initial) {
        initialRevision to initialSequence
      } else {
        val entry = entries.firstOrNull { it.cursor == checkpoint.cursor } ?: return@withLock false
        entry.change.afterRevision to entry.change.sequence
      }
    if (descriptor.revision != position.first || descriptor.sequence != position.second) {
      return@withLock false
    }
    this.checkpoint = checkpoint
    true
  }

  override suspend fun latestCheckpoint(): JournalCheckpoint? = mutex.withLock { checkpoint }

  override suspend fun retentionFloor(): JournalCursor = mutex.withLock { removedThrough }

  override fun close() {
    closed = true
  }

  private fun trimRetention() {
    while (entries.size > retentionPolicy.maxEntries || retainedBytes > retentionPolicy.maxBytes) {
      val removed = entries.removeFirst()
      retainedBytes -= removed.estimatedByteSize
      removedThrough = removed.cursor
    }
  }

  private fun estimateBytes(change: com.zerostudio.idea.flow.event.editor.model.DocumentChange): Long {
    val editMetadata = Math.multiplyExact(change.edits.size.toLong(), 48L)
    val rangeMetadata = Math.multiplyExact(change.changedRangesAfterCommit.size.toLong(), 16L)
    val referenceMetadata =
      if (change.editBatchReference == null) 0L else 64L
    return Math.addExact(
      128L,
      Math.addExact(
        change.edits.sumOf { it.inlineReplacement?.let { text -> com.zerostudio.idea.flow.event.editor.model.TransactionPayloadBudget.inlineBytes(listOf(it)) } ?: 0L },
        Math.addExact(editMetadata, Math.addExact(rangeMetadata, referenceMetadata)),
      ),
    )
  }

  private val initialRevision: DocumentRevision = initialRevision
  private val initialSequence: DocumentSequence = initialSequence
}
