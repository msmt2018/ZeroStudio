package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.model.TransactionPayloadBudget

public data class TransactionBatcherConfig(
  public val maxTransactions: Int = 64,
  public val maxInlineBytes: Long = EditorPayloadLimits.MAX_INLINE_BATCH_BYTES,
) {
  init {
    require(maxTransactions in 1..EditorPayloadLimits.MAX_CHANGES_PER_BATCH)
    require(maxInlineBytes in 1L..EditorPayloadLimits.MAX_INLINE_BATCH_BYTES)
  }
}

/**
 * Single-producer bounded transaction batcher. It never reorders or merges edits; it only groups
 * already-committed transactions whose document revision and sequence cursors are contiguous.
 */
public class TransactionBatcher(
  public val config: TransactionBatcherConfig = TransactionBatcherConfig(),
) {
  private val pending = ArrayList<DocumentChange>(config.maxTransactions)
  private var pendingInlineBytes = 0L

  public fun append(change: DocumentChange): List<DocumentChangeBatch> {
    val emitted = ArrayList<DocumentChangeBatch>(2)
    val changeBytes = TransactionPayloadBudget.inlineBytes(change.edits)
    require(changeBytes <= config.maxInlineBytes) {
      "A single committed change exceeds the configured batch byte budget"
    }

    if (pending.isNotEmpty() && !isContiguous(pending.last(), change)) {
      flush()?.let(emitted::add)
    }

    pending += change
    pendingInlineBytes = Math.addExact(pendingInlineBytes, changeBytes)
    if (
      pending.size >= config.maxTransactions ||
      pendingInlineBytes >= config.maxInlineBytes
    ) {
      flush()?.let(emitted::add)
    }
    return emitted
  }

  public fun flush(): DocumentChangeBatch? {
    if (pending.isEmpty()) return null
    val batch = DocumentChangeBatch(pending.toList())
    pending.clear()
    pendingInlineBytes = 0L
    return batch
  }

  public val pendingTransactionCount: Int
    get() = pending.size

  private fun isContiguous(previous: DocumentChange, next: DocumentChange): Boolean =
    previous.documentId == next.documentId &&
      previous.streamGeneration == next.streamGeneration &&
      previous.afterRevision == next.beforeRevision &&
      previous.sequence.value < Long.MAX_VALUE &&
      next.sequence.value == previous.sequence.value + 1L
}
