package com.zerostudio.idea.flow.event.android.editor

import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration
import com.zerostudio.idea.flow.event.android.callback.callbackFlowFromListener
import com.zerostudio.idea.flow.event.core.delivery.EventDeliveryOptions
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
  bufferCapacity: Int = EventDeliveryOptions.DEFAULT_BUFFER_CAPACITY,
) : CommittedDocumentTransactionSource {
  private val registerListener = register
  private val capacity = bufferCapacity

  override fun committedTransactions(): Flow<CommittedTransactionInput> =
    callbackFlowFromListener(capacity = capacity) { emit ->
      registerListener { input -> emit(input) }
    }
}
