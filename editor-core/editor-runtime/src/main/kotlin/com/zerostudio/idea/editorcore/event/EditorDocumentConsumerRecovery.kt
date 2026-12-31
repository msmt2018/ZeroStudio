package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.editor.journal.JournalReplayCoordinator
import com.zerostudio.idea.flow.event.editor.journal.JournalReplayOutcome
import com.zerostudio.idea.flow.event.editor.journal.JournalReplayRequest
import com.zerostudio.idea.flow.event.editor.processor.ChangeApplyResult
import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import com.zerostudio.idea.flow.event.editor.recovery.DocumentConsumerCursorRebaser
import com.zerostudio.idea.flow.event.editor.recovery.DocumentResyncCoordinator
import com.zerostudio.idea.flow.event.editor.recovery.DocumentResyncRequest
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotInstaller
import com.zerostudio.idea.flow.event.editor.recovery.ResyncResult
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream
import com.zerostudio.idea.flow.event.editor.stream.DocumentConsumerCursor
import com.zerostudio.idea.flow.event.editor.stream.DocumentConsumerRegistration
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.UUID

/** Coordinates bounded journal replay first, then version-checked snapshot recovery. */
internal class EditorDocumentConsumerRecovery(
  private val producer: EditorDocumentStreamSession,
  private val registration: DocumentConsumerRegistration,
  private val processor: DocumentChangeProcessor,
  private val stream: DocumentChangeStream,
  private val snapshotInstaller: DocumentSnapshotInstaller,
  private val config: EditorDocumentConsumerRuntimeConfig,
) {
  suspend fun recover(@Suppress("UNUSED_PARAMETER") cause: ChangeApplyResult): Boolean {
    val requirement = ensureRecoveryRequirement() ?: return false

    if (producer.journal != null) {
      try {
        if (replayJournal()) return true
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        markCurrentHeadAsGap()
      }
    }

    return recoverFromSnapshot(requirement)
  }

  private suspend fun ensureRecoveryRequirement():
    com.zerostudio.idea.flow.event.editor.processor.DocumentRecoveryRequirement? {
    processor.recoveryRequirement()?.let { return it }
    val head = stream.state.value
    val current = processor.state.value
    processor.markGapDetected(
      minimumRevision = maxOf(head.lastCommittedRevision, current.revision),
      minimumSequence = maxOf(head.lastCommittedSequence, current.sequence),
    )
    return processor.recoveryRequirement()
  }

  private suspend fun replayJournal(): Boolean {
    val journal = producer.journal ?: return false
    val coordinator = JournalReplayCoordinator(journal, processor, stream)
    var outcome = coordinator.replayFromCurrentProcessorCursor(
      maxEntriesPerPage = config.journalReplayPageEntries,
      maxBytesPerPage = config.journalReplayPageBytes,
      maxPages = config.journalReplayMaxPagesPerRound,
    )

    repeat(config.journalReplayMaxRounds) {
      when (outcome) {
        is JournalReplayOutcome.Replayed -> {
          val state = processor.state.value
          if (rebaseIfAtHead(state)) return true
          markCurrentHeadAsGap()
          return false
        }
        is JournalReplayOutcome.MoreAvailable -> {
          outcome = coordinator.replayToStreamHead(
            JournalReplayRequest(
              afterCursor = outcome.nextCursor,
              maxEntriesPerPage = config.journalReplayPageEntries,
              maxBytesPerPage = config.journalReplayPageBytes,
              maxPages = config.journalReplayMaxPagesPerRound,
            ),
          )
        }
        is JournalReplayOutcome.AwaitingStreamCommit,
        is JournalReplayOutcome.NeedsSnapshot,
        is JournalReplayOutcome.IntegrityFailure,
        JournalReplayOutcome.PageBudgetTooSmall -> return false
      }
    }
    return false
  }

  private suspend fun recoverFromSnapshot(
    initialRequirement: com.zerostudio.idea.flow.event.editor.processor.DocumentRecoveryRequirement,
  ): Boolean {
    markCurrentHeadAsGap()
    repeat(config.snapshotRetryCount) {
      val current = processor.state.value
      val latestRequirement = processor.recoveryRequirement() ?: initialRequirement
      val request = DocumentResyncRequest(
        requestId = RequestId(UUID.randomUUID().toString()),
        documentId = latestRequirement.documentId,
        streamGeneration = latestRequirement.streamGeneration,
        lastAppliedRevision = current.revision,
        lastAppliedSequence = current.sequence,
        minimumRequiredRevision = maxOf(latestRequirement.minimumRequiredRevision, current.revision),
        minimumRequiredSequence = maxOf(latestRequirement.minimumRequiredSequence, current.sequence),
        timeoutMillis = config.snapshotTimeoutMillis,
      )
      val guardedInstaller = DocumentSnapshotInstaller { lease ->
        awaitSnapshotAtStreamHead(lease.descriptor.revision, lease.descriptor.sequence)
        snapshotInstaller.install(lease)
      }
      val cursorRebaser = DocumentConsumerCursorRebaser { state ->
        stream.rebaseConsumer(registration, state.toStreamCursor())
      }
      val result = DocumentResyncCoordinator(
        processor = processor,
        provider = producer.snapshotProvider,
        installer = guardedInstaller,
        cursorRebaser = cursorRebaser,
      ).resynchronize(request)

      when (result) {
        is ResyncResult.Synchronized -> return true
        is ResyncResult.Rejected -> {
          if (result.reason != ResyncResult.ResyncRejectionReason.RECOVERY_FAILED) return false
          markCurrentHeadAsGap()
        }
      }
    }
    return false
  }

  private suspend fun awaitSnapshotAtStreamHead(
    revision: com.zerostudio.idea.flow.event.editor.identity.DocumentRevision,
    sequence: com.zerostudio.idea.flow.event.editor.identity.DocumentSequence,
  ) {
    val observed = stream.state.value
    if (
      observed.lifecycle != DocumentStreamLifecycle.CLOSED &&
      (observed.lastCommittedRevision < revision || observed.lastCommittedSequence < sequence)
    ) {
      stream.state.first { state ->
        state.lifecycle == DocumentStreamLifecycle.CLOSED ||
          (state.lastCommittedRevision >= revision && state.lastCommittedSequence >= sequence)
      }
    }
    val head = stream.state.value
    check(head.lifecycle != DocumentStreamLifecycle.CLOSED) {
      "Producer stream closed before reaching snapshot revision ${revision.value}"
    }
    check(head.lastCommittedRevision == revision && head.lastCommittedSequence == sequence) {
      "The acquired snapshot is stale relative to the committed stream head; acquire a newer snapshot"
    }
  }

  private suspend fun rebaseIfAtHead(state: ConsumerRevisionState): Boolean = try {
    val head = stream.state.value
    if (
      state.revision != head.lastCommittedRevision ||
      state.sequence != head.lastCommittedSequence ||
      state.streamGeneration != head.streamGeneration
    ) {
      false
    } else {
      stream.rebaseConsumer(registration, state.toStreamCursor())
      true
    }
  } catch (cancelled: CancellationException) {
    throw cancelled
  } catch (_: Exception) {
    false
  }

  private suspend fun markCurrentHeadAsGap() {
    val head = stream.state.value
    val current = processor.state.value
    processor.markGapDetected(
      minimumRevision = maxOf(head.lastCommittedRevision, current.revision),
      minimumSequence = maxOf(head.lastCommittedSequence, current.sequence),
    )
  }

  private fun ConsumerRevisionState.toStreamCursor(): DocumentConsumerCursor =
    DocumentConsumerCursor(
      documentId = documentId,
      streamGeneration = streamGeneration,
      revision = revision,
      sequence = sequence,
      lastTransactionId = lastTransactionId,
    )
}