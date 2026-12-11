package com.zerostudio.idea.editorcore.api

/** Operations are explicit, typed requests; implementations validate revision and permissions. */
public sealed interface EditorOperation {
  public val expectedRevision: Long?

  public data class SetSelection(
    public val selection: EditorSelection,
    override val expectedRevision: Long? = null,
  ) : EditorOperation {
    init {
      require(expectedRevision == null || expectedRevision >= 0L)
    }
  }

  public data class MoveCaret(
    public val target: EditorPosition,
    public val extendSelection: Boolean = false,
    override val expectedRevision: Long? = null,
  ) : EditorOperation {
    init {
      require(expectedRevision == null || expectedRevision >= 0L)
    }
  }

  /** Replaces a half-open selection range with immutable text at the required revision. */
  public data class ReplaceText(
    public val range: EditorSelection,
    public val text: String,
    override val expectedRevision: Long,
  ) : EditorOperation {
    init {
      require(expectedRevision >= 0L) { "expectedRevision must be non-negative" }
    }
  }

  public data object Undo : EditorOperation {
    override val expectedRevision: Long? = null
  }

  public data object Redo : EditorOperation {
    override val expectedRevision: Long? = null
  }
}

public sealed interface EditorOperationResult {
  public data class Applied(public val newRevision: Long) : EditorOperationResult {
    init {
      require(newRevision >= 0L) { "newRevision must be non-negative" }
    }
  }

  public data class Rejected(public val error: EditorApiError) : EditorOperationResult
}

public data class EditorApiError(
  public val code: EditorApiErrorCode,
  public val message: String,
  public val currentRevision: Long? = null,
  public val cause: Throwable? = null,
) {
  init {
    require(message.isNotBlank())
    require(currentRevision == null || currentRevision >= 0L)
  }
}

public enum class EditorApiErrorCode {
  SESSION_CLOSED,
  DOCUMENT_READ_ONLY,
  REVISION_CONFLICT,
  INVALID_RANGE,
  UNSUPPORTED_OPERATION,
  DOCUMENT_IO_FAILURE,
  INTERNAL_FAILURE,
}
