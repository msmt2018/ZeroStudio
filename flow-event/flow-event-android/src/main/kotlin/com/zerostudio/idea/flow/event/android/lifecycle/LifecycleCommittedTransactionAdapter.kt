package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.editor.api.EditorEventAdapter
import com.zerostudio.idea.flow.event.editor.api.CommittedDocumentTransactionSource
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcher
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcherConfig

/**
 * Runs committed editor transaction ingestion only while the LifecycleOwner is active.
 *
 * Each active interval receives a fresh single-use EditorEventAdapter and batcher. Lifecycle stop
 * cancels collection; the adapter's bounded non-cancellable final flush preserves the already
 * committed tail within its configured timeout. Restart registers a fresh callback Flow source.
 */
public class LifecycleCommittedTransactionAdapter(
  private val lifecycleOwner: LifecycleOwner,
  private val source: CommittedDocumentTransactionSource,
  private val dispatcher: DocumentChangeDispatcher,
  private val minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  private val batcherConfig: TransactionBatcherConfig = TransactionBatcherConfig(),
) {
  public fun attach(
    onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit = {},
  ): LifecycleSubscription =
    LifecycleEventCollector(lifecycleOwner, minActiveState).collect {
      val adapter =
        EditorEventAdapter(
          documentId = dispatcher.documentId,
          source = source,
          dispatcher = dispatcher,
          batcher = TransactionBatcher(batcherConfig),
        )
      adapter.start(this, onDispatchResult).join()
    }
}
