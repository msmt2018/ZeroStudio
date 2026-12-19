package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionMapper
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcher
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcherConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import java.util.concurrent.atomic.AtomicBoolean

/** Emits only authoritative, already-committed transaction records from the editor-api boundary. */
public fun interface CommittedDocumentTransactionSource {
  public fun committedTransactions(): Flow<CommittedTransactionInput>
}

/** Per-document adapter from authoritative editor-api commit records into the bounded L3 stream. */
public class EditorEventAdapter(
  private val documentId: DocumentId,
  private val source: CommittedDocumentTransactionSource,
  private val dispatcher: DocumentChangeDispatcher,
  private val batcher: TransactionBatcher = TransactionBatcher(
    TransactionBatcherConfig(
      maxInlineBytes = dispatcher.streamConfig.maxInlineBatchBytes,
      maxStructuralItems = minOf(
        dispatcher.streamConfig.maxBatchStructuralItems,
        EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_BATCH,
        EditorPayloadLimits.MAX_CHANGED_RANGES_PER_BATCH,
      ),
    ),
  ),
  private val finalFlushTimeoutMillis: Long = 2_000L,
) {
  init { require(finalFlushTimeoutMillis > 0L) }
  private val started = AtomicBoolean(false)

  public fun start(
    ownerScope: CoroutineScope,
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit = {},
  ): Job {
    check(started.compareAndSet(false, true)) { "EditorEventAdapter can only be started once" }
    return ownerScope.launch {
      var terminalFailure: Throwable? = null
      try {
        source.committedTransactions().collect { input ->
          require(input.documentId == documentId) {
            "Committed transaction source emitted a different document"
          }
          val change = CommittedTransactionMapper.map(input)
          batcher.append(change).forEach { batch ->
            dispatch(batch, onDispatchResult)
          }
        }
      } catch (failure: Throwable) {
        terminalFailure = failure
        throw failure
      } finally {
        val tail = batcher.flush()
        if (tail != null) {
          try {
            withContext(NonCancellable) {
              withTimeout(finalFlushTimeoutMillis) {
                dispatch(tail, onDispatchResult)
              }
            }
          } catch (flushFailure: Throwable) {
            val original = terminalFailure
            if (original != null) original.addSuppressed(flushFailure) else throw flushFailure
          }
        }
      }
    }
  }

  private suspend fun dispatch(
    batch: DocumentChangeBatch,
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit,
  ) {
    val result = dispatcher.dispatch(batch)
    onDispatchResult(result)
    check(result !is DocumentStreamPublishResult.JournalRejected) {
      "Document journal rejected a committed transaction batch"
    }
  }
}
