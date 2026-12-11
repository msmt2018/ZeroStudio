package com.zerostudio.idea.editorcore.api

/** Immutable state snapshot; revisions allow consumers to reject stale observations. */
public data class EditorSessionState(
  public val lifecycle: EditorSessionLifecycle,
  public val documentRevision: Long,
  public val selection: EditorSelection,
  public val caret: EditorCaret,
  public val isDirty: Boolean,
  public val isReadOnly: Boolean,
  public val failure: EditorSessionFailure? = null,
) {
  init {
    require(documentRevision >= 0L) { "documentRevision must be non-negative" }
    require(failure == null || lifecycle == EditorSessionLifecycle.FAILED) {
      "failure details are only valid while the session is FAILED"
    }
    require(failure == null || failure.documentRevision <= documentRevision) {
      "failure revision cannot be newer than the session revision"
    }
  }
}

public enum class EditorSessionLifecycle {
  CREATED,
  READY,
  LOADING,
  SAVING,
  FAILED,
  CLOSING,
  CLOSED,
}

public data class EditorSelection(
  public val anchor: EditorPosition,
  public val active: EditorPosition,
) {
  public val isEmpty: Boolean get() = anchor == active
  public val start: EditorPosition get() = minOf(anchor, active)
  public val end: EditorPosition get() = maxOf(anchor, active)
}

public data class EditorCaret(
  public val position: EditorPosition,
  public val affinity: CaretAffinity = CaretAffinity.DOWNSTREAM,
)

public data class EditorPosition(
  /** Global byte offset in the logical document, never a page-local offset. */
  public val byteOffset: Long,
  /** Zero-based logical line index. */
  public val line: Long,
  /** Zero-based UTF-16 column within the logical line. */
  public val columnUtf16: Int,
) : Comparable<EditorPosition> {
  init {
    require(byteOffset >= 0L) { "byteOffset must be non-negative" }
    require(line >= 0L) { "line must be non-negative" }
    require(columnUtf16 >= 0) { "columnUtf16 must be non-negative" }
  }

  override fun compareTo(other: EditorPosition): Int = byteOffset.compareTo(other.byteOffset)
}

public enum class CaretAffinity {
  UPSTREAM,
  DOWNSTREAM,
}
