package com.zerostudio.idea.editorcore.api

import java.io.Closeable

/**
 * Authoritative logical document contract consumed by editor hosts and adapters.
 *
 * Coordinates are global to the document. Implementations may use a piece tree,
 * paged buffers, or another storage strategy, but must preserve the observable
 * contract and never expose page-local offsets.
 */
public interface EditorDocumentModel : Closeable {
  public val documentId: EditorDocumentId
  public val revision: Long
  public val byteLength: Long
  public val lineCount: Long
  public val isReadOnly: Boolean

  /** Reads a bounded logical text window at global UTF-16 offsets. */
  public fun readText(range: EditorTextRange): EditorTextWindow

  /** Converts a logical UTF-16 offset to a global byte offset. */
  public fun utf16OffsetToByteOffset(offset: Long): Long

  /** Converts a global byte offset to a logical UTF-16 offset. */
  public fun byteOffsetToUtf16Offset(offset: Long): Long

  /** Applies an atomic edit if [request.expectedRevision] matches the current revision. */
  public fun applyEdit(request: EditorEditRequest): EditorEditResult

  /** Returns a consistent immutable metadata snapshot. */
  public fun snapshot(): EditorDocumentSnapshot

  override fun close()
}

/** Half-open range in global logical UTF-16 offsets: [start, end). */
public data class EditorTextRange(
  public val start: Long,
  public val end: Long,
) {
  init {
    require(start >= 0L) { "start must be non-negative" }
    require(end >= start) { "end must not precede start" }
  }

  public val length: Long get() = end - start
  public val isEmpty: Boolean get() = start == end
}

/** A bounded read result; offsets identify its location in the logical document. */
public data class EditorTextWindow(
  public val range: EditorTextRange,
  public val text: String,
  public val revision: Long,
  public val isStartOfDocument: Boolean,
  public val isEndOfDocument: Boolean,
) {
  init {
    require(revision >= 0L) { "revision must be non-negative" }
    require(text.length.toLong() == range.length) {
      "text length must match the requested UTF-16 range"
    }
  }
}

/** Atomic replacement request with optimistic concurrency control. */
public data class EditorEditRequest(
  public val range: EditorTextRange,
  public val replacement: String,
  public val expectedRevision: Long,
) {
  init {
    require(expectedRevision >= 0L) { "expectedRevision must be non-negative" }
  }
}

public sealed interface EditorEditResult {
  public data class Applied(
    public val revision: Long,
    public val byteLength: Long,
    public val affectedRange: EditorTextRange,
  ) : EditorEditResult {
    init {
      require(revision >= 0L)
      require(byteLength >= 0L)
    }
  }

  public data class Rejected(
    public val reason: EditorEditRejection,
    public val currentRevision: Long,
  ) : EditorEditResult {
    init {
      require(currentRevision >= 0L)
    }
  }
}

public enum class EditorEditRejection {
  READ_ONLY,
  REVISION_CONFLICT,
  RANGE_OUT_OF_BOUNDS,
  INVALID_TEXT_BOUNDARY,
  DOCUMENT_CLOSED,
}

/** Immutable, internally consistent document metadata. */
public data class EditorDocumentSnapshot(
  public val documentId: EditorDocumentId,
  public val revision: Long,
  public val byteLength: Long,
  public val lineCount: Long,
  public val isReadOnly: Boolean,
  public val isDirty: Boolean,
) {
  init {
    require(revision >= 0L)
    require(byteLength >= 0L)
    require(lineCount >= 0L)
  }
}
