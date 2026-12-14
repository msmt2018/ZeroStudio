package com.zerostudio.idea.flow.event.editor.api

import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionMapper
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import java.util.concurrent.atomic.AtomicBoolean

/** Emits only authoritative, already-committed transaction records from the editor-api boundary. */
public fun interface CommittedDocumentTransactionSource {
  public fun committedTransactions(): Flow<CommittedTransactionInput>
}

/** Single-owner adapter from editor-api commit records into the bounded L3 document stream. */
public class EditorEventAdapter(
  private val source: CommittedDocumentTransactionSource,
  private val dispatcher: DocumentChangeDispatcher,
  private val batcher: TransactionBatcher = TransactionBatcher(),
) {
  private val started = AtomicBoolean(false)

  public fun start(
    ownerScope: CoroutineScope,
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit = {},
  ): Job {
    check(started.compareAndSet(false, true)) { "EditorEventAdapter can only be started once" }
    return ownerScope.launch {
      source.committedTransactions().collect { input ->
        val change = CommittedTransactionMapper.map(input)
        batcher.append(change).forEach { batch ->
          dispatch(batch, onDispatchResult)
        }
      }
      batcher.flush()?.let { dispatch(it, onDispatchResult) }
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
