package com.zerostudio.idea.flow.event.editor.transaction

import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits
import com.zerostudio.idea.flow.event.editor.model.TextEditDescriptor
import com.zerostudio.idea.flow.event.editor.model.Utf8ByteLength

/** Computes transaction payload size without allocating encoded copies of inline strings. */
public object TransactionPayloadBudget {
  public fun inlineBytes(edits: List<TextEditDescriptor>): Long {
    var total = 0L
    for (edit in edits) {
      val replacement = edit.inlineReplacement ?: continue
      val bytes = Utf8ByteLength.count(replacement)
      total = Math.addExact(total, bytes)
    }
    return total
  }

  public fun requireWithinTransactionBudget(edits: List<TextEditDescriptor>) {
    require(edits.size <= EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_CHANGE) {
      "Too many inline edit descriptors; use an edit-batch reference"
    }
    require(inlineBytes(edits) <= EditorPayloadLimits.MAX_INLINE_CHANGE_BYTES) {
      "Inline replacement payload exceeds the transaction budget; use payload references"
    }
  }
}
