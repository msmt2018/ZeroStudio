package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorSet

/**
 * A version-bound edit plan produced from the exact cursor state used by a multi-cursor command.
 *
 * [sourceCursors] is the unmodified session state. [effectiveCursors] is the deterministic,
 * coalesced state whose ranges are each edited exactly once. [transaction] is the single atomic
 * document transaction to submit to [EditorDocument.apply].
 *
 * The plan does not mutate a document or cursor state. The document owner remains responsible for
 * validating the expected version and committing all edits atomically. After a successful commit,
 * the caller must transform [effectiveCursors] through the committed edit delta before publishing
 * the next session cursor state.
 */
data class MultiCursorEditPlan(
  val sourceCursors: EditorCursorSet,
  val effectiveCursors: EditorCursorSet,
  val transaction: EditTransaction,
) {
  init {
    require(transaction.edits.size == effectiveCursors.size) {
      "Every effective cursor must produce exactly one document edit"
    }
  }

  val expectedVersion: DocumentVersion get() = transaction.expectedVersion
}

/**
 * Builds one atomic [EditTransaction] for a set of simultaneous caret/selection replacements.
 *
 * This planner centralizes collision handling before storage is touched. Overlapping selections
 * and duplicate carets are coalesced using [EditorCursorSet.coalescedForEditing]; adjacent
 * non-empty selections remain independent. The resulting transaction is submitted once to the
 * authoritative [EditorDocument], never applied by mutating Sora's bounded mirror.
 *
 * Replacement callbacks are invoked exactly once per effective cursor, in document order. They
 * must be pure with respect to document state; all document reads must come from the version
 * identified by [expectedVersion].
 */
object MultiCursorEditPlanner {

  fun replaceAll(
    cursors: EditorCursorSet,
    expectedVersion: DocumentVersion,
    replacement: String,
    label: String = "Multi-cursor edit",
    origin: EditOrigin = EditOrigin.USER,
  ): MultiCursorEditPlan = plan(
    cursors = cursors,
    expectedVersion = expectedVersion,
    replacementFor = { replacement },
    label = label,
    origin = origin,
  )

  fun plan(
    cursors: EditorCursorSet,
    expectedVersion: DocumentVersion,
    replacementFor: (EditorCursor) -> String,
    label: String = "Multi-cursor edit",
    origin: EditOrigin = EditOrigin.USER,
  ): MultiCursorEditPlan {
    val effective = cursors.coalescedForEditing()
    val edits = effective.cursors.map { cursor ->
      TextEdit(
        range = cursor.range,
        replacement = replacementFor(cursor),
      )
    }

    return MultiCursorEditPlan(
      sourceCursors = cursors,
      effectiveCursors = effective,
      transaction = EditTransaction(
        expectedVersion = expectedVersion,
        edits = edits,
        label = label,
        origin = origin,
      ),
    )
  }
}
