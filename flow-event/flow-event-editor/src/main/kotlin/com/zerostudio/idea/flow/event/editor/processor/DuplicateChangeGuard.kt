package com.zerostudio.idea.flow.event.editor.processor

import com.zerostudio.idea.flow.event.editor.model.DocumentChange

/** Recognizes only the exact last-applied transaction; older arrivals remain out-of-order. */
public object DuplicateChangeGuard {
  public fun isExactLastDuplicate(
    current: ConsumerRevisionState,
    incoming: DocumentChange,
  ): Boolean =
    incoming.sequence == current.sequence &&
      incoming.transactionId == current.lastTransactionId &&
      incoming.afterRevision == current.revision
}
