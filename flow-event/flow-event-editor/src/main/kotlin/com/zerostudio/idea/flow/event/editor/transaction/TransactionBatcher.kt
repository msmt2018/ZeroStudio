package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.DocumentChangeBatch
import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits

public enum class TransactionBatchingMode {
  /** One committed edit is emitted immediately; intended for interactive typing and IME input. */
  INTERACTIVE_SINGLE,

  /** Contiguous commits are grouped until a count, byte, structural or time budget is reached. */
  BULK_BURST,
}

public data class TransactionBatcherConfig(
  public val mode: TransactionBatchingMode = TransactionBatchingMode.INTERACTIVE_SINGLE,
  public val maxTransactions: Int =
    if (mode == TransactionBatchingMode.INTERACTIVE_SINGLE) 1 else 64,
  public val maxInlineBytes: Long = EditorPayloadLimits.MAX_INLINE_BATCH_BYTES,
  public val maxStructuralItems: Int = 4_096,
  public val maxBatchDelayMillis: Long = 16L,
) {
  init {
    require(maxTransactions in 1..EditorPayloadLimits.MAX_CHANGES_PER_BATCH)
    require(mode != TransactionBatchingMode.INTERACTIVE_SINGLE || maxTransactions == 1) {
      "INTERACTIVE_SINGLE must emit each committed transaction immediately"
    }
    require(maxInlineBytes in 1L..EditorPayloadLimits.MAX_INLINE_BATCH_BYTES)
    require(
      maxStructuralItems in 1..(
        EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_BATCH +
          EditorPayloadLimits.MAX_CHANGED_RANGES_PER_BATCH
        ),
    )
    require(maxBatchDelayMillis > 0L)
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
  private var pendingStructuralItems = 0

  public fun append(change: DocumentChange): List<DocumentChangeBatch> {
    var emitted: ArrayList<DocumentChangeBatch>? = null
    val changeBytes = change.inlinePayloadBytes
    val changeStructuralItems =
      change.edits.size.toLong() + change.changedRangesAfterCommit.size.toLong()

    require(changeStructuralItems <= config.maxStructuralItems.toLong()) {
      "A single committed change exceeds the configured structural-item budget"
    }
    require(changeBytes <= config.maxInlineBytes) {
      "A single committed change exceeds the configured batch byte budget"
    }

    if (
      pending.isNotEmpty() &&
      (!isContiguous(pending[pending.lastIndex], change) ||
        changeBytes > config.maxInlineBytes - pendingInlineBytes ||
        changeStructuralItems > (config.maxStructuralItems - pendingStructuralItems).toLong())
    ) {
      val batch = flush()
      if (batch != null) {
        emitted = ArrayList<DocumentChangeBatch>(2).also { it.add(batch) }
      }
    }

    pending.add(change)
    pendingInlineBytes = Math.addExact(pendingInlineBytes, changeBytes)
    pendingStructuralItems = Math.addExact(pendingStructuralItems, changeStructuralItems.toInt())

    if (
      pending.size >= config.maxTransactions ||
      pendingInlineBytes >= config.maxInlineBytes ||
      pendingStructuralItems >= config.maxStructuralItems
    ) {
      val batch = flush()
      if (batch != null) {
        val output = emitted ?: ArrayList<DocumentChangeBatch>(2).also { emitted = it }
        output.add(batch)
      }
    }

    return emitted ?: emptyList()
  }

  public fun flush(): DocumentChangeBatch? {
    if (pending.isEmpty()) return null
    val batch = DocumentChangeBatch(pending)
    pending.clear()
    pendingInlineBytes = 0L
    pendingStructuralItems = 0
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
