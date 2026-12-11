package com.zerostudio.idea.editorcore.api

/**
 * An ordered, document-scoped batch of edits that implementations must apply
 * atomically. Either every edit is committed at one resulting revision, or the
 * document remains unchanged.
 *
 * Edit ranges are expressed against the same base revision and are interpreted
 * in ascending document order. Ranges must not overlap. Implementations should
 * reject batches whose combined replacement payload exceeds their configured
 * transaction budget rather than partially applying them.
 */
public data class EditorEditTransaction(
  public val documentId: EditorDocumentId,
  public val expectedRevision: Long,
  public val edits: List<EditorTextReplacement>,
) {
  init {
    require(expectedRevision >= 0L) { "expectedRevision must be non-negative" }
    require(edits.isNotEmpty()) { "transaction must contain at least one edit" }
    require(edits.zipWithNext().all { (left, right) -> left.range.end <= right.range.start }) {
      "transaction edits must be ordered and non-overlapping"
    }
  }

  public val replacementUtf16Length: Long
    get() = edits.sumOf { it.replacement.length.toLong() }
}

/** A replacement expressed in global logical UTF-16 coordinates. */
public data class EditorTextReplacement(
  public val range: EditorTextRange,
  public val replacement: String,
)

/** Atomic transaction outcome. A rejected transaction must not mutate the document. */
public sealed interface EditorEditTransactionResult {
  public data class Committed(
    public val revision: Long,
    public val byteLength: Long,
    public val affectedRange: EditorTextRange,
  ) : EditorEditTransactionResult {
    init {
      require(revision >= 0L) { "revision must be non-negative" }
      require(byteLength >= 0L) { "byteLength must be non-negative" }
    }
  }

  public data class Rejected(
    public val reason: EditorEditTransactionRejection,
    public val currentRevision: Long,
    public val rejectedEditIndex: Int? = null,
  ) : EditorEditTransactionResult {
    init {
      require(currentRevision >= 0L) { "currentRevision must be non-negative" }
      require(rejectedEditIndex == null || rejectedEditIndex >= 0) {
        "rejectedEditIndex must be non-negative"
      }
    }
  }
}

public enum class EditorEditTransactionRejection {
  DOCUMENT_ID_MISMATCH,
  DOCUMENT_CLOSED,
  READ_ONLY,
  REVISION_CONFLICT,
  RANGE_OUT_OF_BOUNDS,
  INVALID_TEXT_BOUNDARY,
  OVERLAPPING_EDITS,
  TRANSACTION_LIMIT_EXCEEDED,
  STORAGE_FAILURE,
}

/**
 * Optional extension for document implementations with atomic multi-edit support.
 * Keeping this separate from [EditorDocumentModel] preserves compatibility for
 * implementations that only support single-edit operations.
 */
public interface TransactionalEditorDocument : EditorDocumentModel {
  public fun applyTransaction(transaction: EditorEditTransaction): EditorEditTransactionResult
}
