package com.zerostudio.idea.flow.event.android.editor

import com.zerostudio.idea.flow.event.android.callback.CallbackFlowAdapter
import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration
import com.zerostudio.idea.flow.event.editor.api.CommittedDocumentTransactionSource
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import kotlinx.coroutines.flow.Flow

/**
 * Adapts the editor-api's authoritative post-commit callback into a bounded cold Flow.
 *
 * The callback must be invoked only after the editor-api transaction is committed and must carry
 * the complete immutable commit record. Raw Sora ContentListener callbacks are not accepted here:
 * they do not carry the authoritative transaction ID, revision or stream sequence.
 *
 * Registration must be exception-safe and return a handle that unregisters the listener exactly
 * once. Callback overflow closes the Flow explicitly rather than dropping a committed record.
 */
public class CommittedTransactionCallbackSource(
  register: (listener: (CommittedTransactionInput) -> Unit) -> ListenerRegistration,
  bufferCapacity: Int = CallbackFlowAdapter.DEFAULT_BUFFER_CAPACITY,
) : CommittedDocumentTransactionSource {
  private val adapter = CallbackFlowAdapter<CommittedTransactionInput>(bufferCapacity)
  private val registerListener = register

  override fun committedTransactions(): Flow<CommittedTransactionInput> =
    adapter.asFlow(registerListener)
}
