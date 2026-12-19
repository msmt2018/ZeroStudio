package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.model.TransactionPayloadBudget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.ArrayDeque

/**
 * Bounded process-local journal. It is volatile and must never be advertised as durable.
 * External payloads are pinned when a ChangePayloadRetentionStore is supplied; without one, their
 * owner remains responsible for keeping referenced resources available for replay.
 * Appends validate the complete batch before mutating the journal, preserving batch atomicity.
 */
public class InMemoryDocumentChangeJournal(
  public val documentId: DocumentId,
  public val streamGeneration: StreamGeneration,
  initialRevision: DocumentRevision,
  initialSequence: DocumentSequence,
  public val retentionPolicy: JournalRetentionPolicy = JournalRetentionPolicy(),
  private val payloadRetentionStore: ChangePayloadRetentionStore? = null,
) : DocumentChangeJournal {
  override val durability: JournalDurability = JournalDurability.VOLATILE
  private val mutex = Mutex()
  private val entries = ArrayDeque<JournalEntry>()
  private val cursorByPosition = HashMap<Pair<DocumentRevision, DocumentSequence>, JournalCursor>()
  private val payloadLeaseLock = Any()
  private val payloadLeasesByCursor = HashMap<JournalCursor, List<ChangePayloadRetentionLease>>()
  private val initialRevision: DocumentRevision = initialRevision
  private val initialSequence: DocumentSequence = initialSequence
  private var nextCursor = JournalCursor.Initial.next()
  private var latestRevision = initialRevision
  private var latestSequence = initialSequence
  private var removedThrough = JournalCursor.Initial
  private var removedThroughRevision = initialRevision
  private var removedThroughSequence = initialSequence
  private var retainedBytes = 0L
  private var checkpoint: JournalCheckpoint? = null
  @Volatile private var closed = false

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
    if (latestSequence.value == Long.MAX_VALUE || first.sequence != latestSequence.next()) {
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.SEQUENCE_GAP)
    }

    var cursor = nextCursor
    var revision = latestRevision
    var sequence = latestSequence
    var batchBytes = 0L
    val pending = ArrayList<JournalEntry>(batch.changes.size)
    val pendingPayloadLeases = LinkedHashMap<JournalCursor, List<ChangePayloadRetentionLease>>()

    for (change in batch.changes) {
      val rejection = when {
        cursor.value == Long.MAX_VALUE -> JournalAppendRejection.CURSOR_EXHAUSTED
        change.beforeRevision != revision -> JournalAppendRejection.REVISION_GAP
        sequence.value == Long.MAX_VALUE || change.sequence != sequence.next() ->
          JournalAppendRejection.SEQUENCE_GAP
        else -> null
      }
      if (rejection != null) {
        closePendingLeases(pendingPayloadLeases)
        return@withLock JournalAppendResult.Rejected(rejection)
      }

      val estimated = try {
        estimateBytes(change)
      } catch (_: ArithmeticException) {
        closePendingLeases(pendingPayloadLeases)
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.JOURNAL_STORAGE_FAILURE)
      }
      if (estimated > retentionPolicy.maxBytes) {
        closePendingLeases(pendingPayloadLeases)
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.ENTRY_EXCEEDS_BYTE_BUDGET)
      }
      batchBytes = try {
        Math.addExact(batchBytes, estimated)
      } catch (_: ArithmeticException) {
        closePendingLeases(pendingPayloadLeases)
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.BATCH_EXCEEDS_RETENTION_LIMIT)
      }

      val leases = ArrayList<ChangePayloadRetentionLease>()
      try {
        for (reference in change.journalPayloadReferences()) {
          val lease = payloadRetentionStore?.retain(reference)
          if (payloadRetentionStore != null && lease == null) {
            closeLeases(leases)
            closePendingLeases(pendingPayloadLeases)
            return@withLock JournalAppendResult.Rejected(JournalAppendRejection.PAYLOAD_UNAVAILABLE)
          }
          if (lease != null) {
            if (lease.reference != reference) {
              closeLeases(lease)
              closeLeases(leases)
              closePendingLeases(pendingPayloadLeases)
              return@withLock JournalAppendResult.Rejected(JournalAppendRejection.JOURNAL_STORAGE_FAILURE)
            }
            leases += lease
          }
        }
      } catch (cancelled: CancellationException) {
        closeLeases(leases)
        closePendingLeases(pendingPayloadLeases)
        throw cancelled
      } catch (_: Exception) {
        closeLeases(leases)
        closePendingLeases(pendingPayloadLeases)
        return@withLock JournalAppendResult.Rejected(JournalAppendRejection.JOURNAL_STORAGE_FAILURE)
      }
      if (leases.isNotEmpty()) pendingPayloadLeases[cursor] = leases
      pending += JournalEntry(cursor, change, estimated, JournalIntegrity.compute(change))
      revision = change.afterRevision
      sequence = change.sequence
      cursor = cursor.next()
    }

    if (pending.size > retentionPolicy.maxEntries || batchBytes > retentionPolicy.maxBytes) {
      closePendingLeases(pendingPayloadLeases)
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.BATCH_EXCEEDS_RETENTION_LIMIT)
    }

    val committed = synchronized(payloadLeaseLock) {
      if (closed) {
        false
      } else {
        pendingPayloadLeases.forEach { (entryCursor, leases) ->
          payloadLeasesByCursor[entryCursor] = leases
        }
        pending.forEach { entry ->
          entries.addLast(entry)
          cursorByPosition[entry.change.afterRevision to entry.change.sequence] = entry.cursor
          retainedBytes = Math.addExact(retainedBytes, entry.estimatedByteSize)
        }
        latestRevision = revision
        latestSequence = sequence
        nextCursor = cursor
        trimRetention()
        true
      }
    }
    if (!committed) {
      closePendingLeases(pendingPayloadLeases)
      return@withLock JournalAppendResult.Rejected(JournalAppendRejection.JOURNAL_CLOSED)
    }
    JournalAppendResult.Appended(pending.first().cursor, pending.last().cursor)
  }
  override suspend fun replayAfter(
    cursor: JournalCursor,
    maxEntries: Int,
    maxBytes: Long,
  ): JournalReplayResult = mutex.withLock {
    if (closed) return@withLock JournalReplayResult.JournalClosed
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
    val nextPageCursor = page.lastOrNull()?.cursor ?: cursor
    val hasMore = entries.any { it.cursor > nextPageCursor }
    JournalReplayResult.Page(
      JournalReplayPage(
        entries = page,
        nextCursor = nextPageCursor,
        hasMore = hasMore,
        retentionFloor = removedThrough,
      ),
    )
  }

  override suspend fun cursorAt(
    revision: DocumentRevision,
    sequence: DocumentSequence,
  ): JournalCursor? = mutex.withLock {
    when {
      revision == removedThroughRevision && sequence == removedThroughSequence -> removedThrough
      removedThrough == JournalCursor.Initial &&
        revision == initialRevision && sequence == initialSequence -> JournalCursor.Initial
      else -> cursorByPosition[revision to sequence]
    }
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
      when (checkpoint.cursor) {
        JournalCursor.Initial -> initialRevision to initialSequence
        removedThrough -> removedThroughRevision to removedThroughSequence
        else -> {
          val entry = entries.firstOrNull { it.cursor == checkpoint.cursor } ?: return@withLock false
          entry.change.afterRevision to entry.change.sequence
        }
      }
    if (descriptor.revision != position.first || descriptor.sequence != position.second) {
      return@withLock false
    }
    this.checkpoint = checkpoint
    true
  }

  override suspend fun latestCheckpoint(): JournalCheckpoint? = mutex.withLock { if (closed) null else checkpoint }

  override suspend fun retentionFloor(): JournalCursor = mutex.withLock { removedThrough }

  override fun close() {
    val leases = synchronized(payloadLeaseLock) {
      if (closed) return
      closed = true
      payloadLeasesByCursor.values.flatten().also { payloadLeasesByCursor.clear() }
    }
    closeLeases(leases)
  }

  private fun trimRetention() {
    while (entries.size > retentionPolicy.maxEntries || retainedBytes > retentionPolicy.maxBytes) {
      val removed = entries.removeFirst()
      retainedBytes -= removed.estimatedByteSize
      cursorByPosition.remove(removed.change.afterRevision to removed.change.sequence)
      releasePayloadLeases(removed.cursor)
      removedThrough = removed.cursor
      removedThroughRevision = removed.change.afterRevision
      removedThroughSequence = removed.change.sequence
    }
    if (checkpoint?.cursor?.let { it < removedThrough } == true) checkpoint = null
  }

  private fun releasePayloadLeases(cursor: JournalCursor) {
    val leases = synchronized(payloadLeaseLock) { payloadLeasesByCursor.remove(cursor).orEmpty() }
    closeLeases(leases)
  }

  private fun closePendingLeases(pending: Map<JournalCursor, List<ChangePayloadRetentionLease>>) {
    closeLeases(pending.values.flatten())
  }

  private fun closeLeases(leases: Iterable<ChangePayloadRetentionLease>) {
    var cancellation: CancellationException? = null
    var fatalError: Error? = null
    var failure: Exception? = null

    // Attempt every release even if an earlier lease throws. Cancellation and JVM Errors are
    // retained and rethrown after cleanup rather than swallowed or allowed to skip later leases.
    for (lease in leases) {
      try {
        lease.close()
      } catch (cancelled: CancellationException) {
        if (cancellation == null) cancellation = cancelled else cancellation.addSuppressed(cancelled)
      } catch (error: Error) {
        if (fatalError == null) fatalError = error else fatalError.addSuppressed(error)
      } catch (cause: Exception) {
        if (failure == null) failure = cause else failure.addSuppressed(cause)
      }
    }

    cancellation?.let { cancelled ->
      fatalError?.let(cancelled::addSuppressed)
      failure?.let(cancelled::addSuppressed)
      throw cancelled
    }
    fatalError?.let { error ->
      failure?.let(error::addSuppressed)
      throw error
    }
    failure?.let { throw it }
  }

  private fun closeLeases(lease: ChangePayloadRetentionLease) {
    closeLeases(listOf(lease))
  }

  private fun estimateBytes(change: DocumentChange): Long {
    val inlineBytes = TransactionPayloadBudget.inlineBytes(change.edits)
    val editMetadata = Math.multiplyExact(change.edits.size.toLong(), 48L)
    val rangeMetadata = Math.multiplyExact(change.changedRangesAfterCommit.size.toLong(), 16L)
    val editReferenceCount = change.edits.count { it.payloadReference != null }
    val referenceCount = editReferenceCount + if (change.editBatchReference == null) 0 else 1
    val referenceMetadata = Math.multiplyExact(referenceCount.toLong(), 128L)
    return Math.addExact(
      128L,
      Math.addExact(inlineBytes, Math.addExact(editMetadata, Math.addExact(rangeMetadata, referenceMetadata))),
    )
  }
}
