package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.journal.DocumentChangeJournal
import com.zerostudio.idea.flow.event.editor.journal.JournalDurability
import com.zerostudio.idea.flow.event.editor.journal.JournalAppendRejection
import com.zerostudio.idea.flow.event.editor.journal.JournalAppendResult
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Producer-facing admission facade. When a journal is configured, every batch is appended before
 * it is dispatched to the live stream. Non-suspending dispatch is explicitly unavailable then.
 */
public class DocumentChangeDispatcher(
  private val stream: DocumentChangeStream,
  private val journal: DocumentChangeJournal? = null,
) {
  public val streamConfig: DocumentStreamConfig
    get() = stream.config

  public val documentId: DocumentId
    get() = stream.documentId

  public val streamGeneration: StreamGeneration
    get() = stream.streamGeneration

  public val lastCommittedRevision: DocumentRevision
    get() = stream.state.value.lastCommittedRevision

  public val lastCommittedSequence: DocumentSequence
    get() = stream.state.value.lastCommittedSequence

  /** Null means the caller explicitly configured no journal; VOLATILE is not durable. */
  public val journalDurability: JournalDurability?
    get() = journal?.durability

  private val dispatchMutex = Mutex()
  private var journalOutOfSync = false

  public suspend fun dispatch(batch: DocumentChangeBatch): DocumentStreamPublishResult =
    dispatchMutex.withLock {
      journal?.let { activeJournal ->
        if (journalOutOfSync) {
          stream.recordCommittedWithoutDelivery(batch, journalFailure = true)
          return@withLock DocumentStreamPublishResult.JournalRejected(
            JournalAppendRejection.JOURNAL_OUT_OF_SYNC,
          )
        }

        val append =
          try {
            activeJournal.append(batch)
          } catch (cancelled: CancellationException) {
            stream.recordCommittedWithoutDelivery(batch, journalFailure = true)
            journalOutOfSync = true
            throw cancelled
          } catch (failure: Exception) {
            stream.recordCommittedWithoutDelivery(batch, journalFailure = true)
            journalOutOfSync = true
            return@withLock DocumentStreamPublishResult.JournalRejected(
              JournalAppendRejection.JOURNAL_STORAGE_FAILURE,
            )
          }

        when (append) {
          is JournalAppendResult.Appended -> Unit
          is JournalAppendResult.Rejected -> {
            if (append.reason in COMMITTED_BUT_UNJOURNALED_REASONS) {
              stream.recordCommittedWithoutDelivery(batch, journalFailure = true)
              journalOutOfSync = true
            }
            return@withLock DocumentStreamPublishResult.JournalRejected(append.reason)
          }
        }
      }
      stream.publish(batch)
    }

  public fun tryDispatch(batch: DocumentChangeBatch): DocumentStreamPublishResult {
    if (journal != null) return DocumentStreamPublishResult.JournalAppendRequiresSuspend
    return stream.tryPublish(batch)
  }

  private companion object {
    val COMMITTED_BUT_UNJOURNALED_REASONS =
      setOf(
        JournalAppendRejection.JOURNAL_CLOSED,
        JournalAppendRejection.ENTRY_EXCEEDS_BYTE_BUDGET,
        JournalAppendRejection.BATCH_EXCEEDS_RETENTION_LIMIT,
        JournalAppendRejection.PAYLOAD_UNAVAILABLE,
        JournalAppendRejection.REVISION_GAP,
        JournalAppendRejection.SEQUENCE_GAP,
        JournalAppendRejection.CURSOR_EXHAUSTED,
        JournalAppendRejection.JOURNAL_OUT_OF_SYNC,
        JournalAppendRejection.JOURNAL_STORAGE_FAILURE,
      )
  }
}
