package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.model.TextEditDescriptor

/** Validation helpers for deterministic edit and post-commit range ordering. */
public object TransactionOrdering {
  public fun requireBaseRevisionOrder(edits: List<TextEditDescriptor>) {
    for (index in 1 until edits.size) {
      val previous = edits[index - 1].range
      val current = edits[index].range
      require(previous.endExclusive <= current.start) {
        "Transaction edits must be sorted and non-overlapping in base-revision coordinates"
      }
      require(previous.start != current.start || (!previous.isEmpty && !current.isEmpty)) {
        "Edits sharing a start offset are ambiguous"
      }
    }
  }

  public fun requireCommittedRangeOrder(ranges: List<TextByteRange>) {
    for (index in 1 until ranges.size) {
      val previous = ranges[index - 1]
      val current = ranges[index]
      require(previous.endExclusive <= current.start) {
        "Committed changed ranges must be sorted and non-overlapping"
      }
    }
  }
}
