package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionMapper
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcher
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcherConfig
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatchingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit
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
      mode = TransactionBatchingMode.INTERACTIVE_SINGLE,
      maxInlineBytes = dispatcher.streamConfig.maxInlineBatchBytes,
      maxStructuralItems = dispatcher.streamConfig.maxBatchStructuralItems,
    ),
  ),
  private val finalFlushTimeoutMillis: Long = 2_000L,
) {
  init {
    require(finalFlushTimeoutMillis > 0L)
  }

  private val started = AtomicBoolean(false)

  public fun start(
    ownerScope: CoroutineScope,
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit = {},
    onJournalRejected: suspend (DocumentStreamPublishResult.JournalRejected) -> Unit = {},
  ): Job {
    check(started.compareAndSet(false, true)) { "EditorEventAdapter can only be started once" }
    return ownerScope.launch {
      var terminalFailure: Throwable? = null
      try {
        coroutineScope {
          val inputs = Channel<CommittedTransactionInput>(dispatcher.streamConfig.bufferCapacity)
          val producer = launch {
            try {
              source.committedTransactions().collect { input ->
                require(input.documentId == documentId) {
                  "Committed transaction source emitted a different document"
                }
                inputs.send(input)
              }
              inputs.close()
            } catch (failure: Throwable) {
              inputs.close(failure)
              throw failure
            }
          }

          var pendingSinceNanos = 0L
          val maxDelayNanos = TimeUnit.MILLISECONDS.toNanos(batcher.config.maxBatchDelayMillis)

          try {
            while (true) {
              val received =
                if (
                  batcher.config.mode == TransactionBatchingMode.INTERACTIVE_SINGLE ||
                  batcher.pendingTransactionCount == 0
                ) {
                  inputs.receiveCatching()
                } else {
                  val elapsed = (System.nanoTime() - pendingSinceNanos).coerceAtLeast(0L)
                  val remainingNanos = maxDelayNanos - elapsed
                  if (remainingNanos <= 0L) {
                    batcher.flush()?.let { dispatch(it, onDispatchResult, onJournalRejected) }
                    pendingSinceNanos = 0L
                    continue
                  }
                  val remainingMillis =
                    maxOf(1L, TimeUnit.NANOSECONDS.toMillis(remainingNanos))
                  val timedReceive = withTimeoutOrNull(remainingMillis) {
                    inputs.receiveCatching()
                  }
                  if (timedReceive == null) {
                    batcher.flush()?.let { dispatch(it, onDispatchResult, onJournalRejected) }
                    pendingSinceNanos = 0L
                    continue
                  }
                  timedReceive
                }

              if (received.isClosed) {
                received.exceptionOrNull()?.let { throw it }
                break
              }

              val input = received.getOrThrow()
              val pendingBeforeAppend = batcher.pendingTransactionCount
              val change = CommittedTransactionMapper.map(input)
              val emitted = batcher.append(change)
              emitted.forEach { batch ->
                dispatch(batch, onDispatchResult, onJournalRejected)
              }
              if (batcher.pendingTransactionCount == 0) {
                pendingSinceNanos = 0L
              } else if (pendingBeforeAppend == 0 || emitted.isNotEmpty()) {
                // A non-contiguous append may flush the previous burst and start a new one.
                pendingSinceNanos = System.nanoTime()
              }
            }
          } finally {
            producer.cancelAndJoin()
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
                dispatch(tail, onDispatchResult, onJournalRejected)
              }
            }
          } catch (flushFailure: Throwable) {
            val original = terminalFailure
            if (original != null) {
              original.addSuppressed(flushFailure)
            } else {
              throw flushFailure
            }
          }
        }
      }
    }
  }

  private suspend fun dispatch(
    batch: DocumentChangeBatch,
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit,
    onJournalRejected: suspend (DocumentStreamPublishResult.JournalRejected) -> Unit,
  ) {
    val result = dispatcher.dispatch(batch)
    onDispatchResult(result)
    if (result is DocumentStreamPublishResult.JournalRejected) {
      onJournalRejected(result)
    }
  }
}
