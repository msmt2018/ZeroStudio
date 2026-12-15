package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.journal.DocumentChangeJournal
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotProvider
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One open document producer lifetime. The stream is exposed for consumer registration; producer
 * and journal teardown remain owned by EditorDocumentStreamRuntime.
 */
public class EditorDocumentStreamSession internal constructor(
  public val stream: DocumentChangeStream,
  public val dispatcher: DocumentChangeDispatcher,
  private val source: EditorDocumentCommittedTransactionSource,
  private val binding: EditorDocumentFlowEventBinding,
  internal val journal: DocumentChangeJournal?,
  private val snapshotProviderOwner: EditorDocumentSnapshotProvider,
) {
  private val closeMutex = Mutex()
  private var producerStopped: Boolean = false
  private var journalClosed: Boolean = false

  /** Version-bound snapshots for recovery requests on this producer generation. */
  public val snapshotProvider: DocumentSnapshotProvider
    get() = snapshotProviderOwner

  public val streamGeneration: StreamGeneration
    get() = stream.streamGeneration

  public val isProducerActive: Boolean
    get() = binding.isActive

  internal suspend fun stopProducerAndJoin() {
    closeMutex.withLock {
      if (!producerStopped) {
        snapshotProviderOwner.retire()
        binding.closeAndJoin()
        source.close()
        producerStopped = true
      }
    }
  }

  internal suspend fun closeJournal() {
    closeMutex.withLock {
      if (!journalClosed) {
        journal?.close()
        journalClosed = true
      }
    }
  }
}
