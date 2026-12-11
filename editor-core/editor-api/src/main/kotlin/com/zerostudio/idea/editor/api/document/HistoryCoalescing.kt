package com.zerostudio.idea.editor.api.document

import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Metadata captured for a committed edit that may be coalesced with the immediately preceding
 * undo-history entry. This value contains no storage references; the storage engine remains the
 * owner of reversible Piece Tree slices and payload accounting.
 *
 * Coalescing is deliberately conservative: only edits of the same kind and origin, performed
 * within the policy time window, with a continuous cursor/selection state and bounded combined
 * payload may merge. Version continuity alone is insufficient because unrelated commands can
 * occur without changing the document.
 */
data class HistoryMergeDescriptor(
  val documentVersion: DocumentVersion,
  val kind: HistoryMergeKind,
  val origin: EditOrigin,
  val cursorContinuity: CursorContinuityToken,
  val committedAtMillis: Long,
  val payloadBytes: Long,
) {
  init {
    require(committedAtMillis >= 0L)
    require(payloadBytes >= 0L)
  }
}

/** Operation classes whose semantic boundaries must be preserved in undo history. */
enum class HistoryMergeKind {
  /** Character insertion/deletion originating from continuous text input. */
  TYPING,
  /** Backspace/delete operations; direction is distinguished to avoid surprising merges. */
  BACKSPACE,
  DELETE_FORWARD,
  /** Repeated indentation or whitespace edits. */
  WHITESPACE,
  /** All other operations are intentionally non-coalescing. */
  DISCRETE,
}

/**
 * Opaque identity for the cursor/selection continuity at an edit boundary.
 *
 * The session layer creates a token from stable cursor IDs, directional endpoints and relevant
 * selection state. Consumers must not derive continuity from list indices or cursor count alone.
 */
@JvmInline
value class CursorContinuityToken(val value: String) {
  init {
    require(value.isNotBlank())
  }
}

/**
 * Determines whether two adjacent history descriptors can represent one undo step.
 *
 * This predicate is pure and does not mutate history. Storage implementations must additionally
 * verify that the candidate entry is the current history tail and that no intervening operation
 * invalidated its retained edit record.
 */
object HistoryCoalescing {
  fun canMerge(
    previous: HistoryMergeDescriptor,
    next: HistoryMergeDescriptor,
    policy: DocumentHistoryPolicy,
  ): Boolean {
    if (previous.kind == HistoryMergeKind.DISCRETE || next.kind == HistoryMergeKind.DISCRETE) {
      return false
    }
    if (previous.kind != next.kind || previous.origin != next.origin) return false
    if (previous.cursorContinuity != next.cursorContinuity) return false
    if (next.committedAtMillis < previous.committedAtMillis) return false
    if (next.committedAtMillis - previous.committedAtMillis > policy.mergeDelayMillis) return false
    if (previous.payloadBytes > policy.maxMergeEditBytes ||
      next.payloadBytes > policy.maxMergeEditBytes
    ) return false
    if (previous.payloadBytes > policy.maxMergeEditBytes - next.payloadBytes) return false
    return true
  }
}
