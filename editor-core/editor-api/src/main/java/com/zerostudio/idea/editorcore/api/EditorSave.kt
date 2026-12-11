package com.zerostudio.idea.editorcore.api

/**
 * Save request for a document session.
 *
 * The requested revision is captured before save starts. Implementations must
 * never report a newer revision as persisted unless that revision's contents
 * were actually written. If edits continue while saving, the result can report
 * that the document remains dirty.
 */
public data class EditorSaveRequest(
  public val targetUri: String? = null,
  public val expectedRevision: Long,
  public val options: EditorSaveOptions = EditorSaveOptions(),
) {
  init {
    require(targetUri == null || targetUri.isNotBlank()) { "targetUri must not be blank" }
    require(expectedRevision >= 0L) { "expectedRevision must be non-negative" }
  }
}

/** Controls save behavior without exposing storage-provider implementation details. */
public data class EditorSaveOptions(
  /** Request a provider-level atomic replacement where the provider supports it. */
  public val requireAtomicReplacement: Boolean = false,
  /** Preserve source encoding, BOM and line-ending metadata when saving in place. */
  public val preserveByteMetadata: Boolean = true,
  /** Allow replacing a destination that changed since it was opened. */
  public val overwriteExternalChanges: Boolean = false,
)

/** Outcome of persisting a captured document revision. */
public sealed interface EditorSaveResult {
  public data class Saved(
    public val persistedRevision: Long,
    public val bytesWritten: Long,
    public val targetUri: String,
    public val isDocumentDirty: Boolean,
    public val usedAtomicReplacement: Boolean,
  ) : EditorSaveResult {
    init {
      require(persistedRevision >= 0L) { "persistedRevision must be non-negative" }
      require(bytesWritten >= 0L) { "bytesWritten must be non-negative" }
      require(targetUri.isNotBlank()) { "targetUri must not be blank" }
    }
  }

  public data class Rejected(
    public val reason: EditorSaveRejection,
    public val currentRevision: Long,
    public val message: String,
  ) : EditorSaveResult {
    init {
      require(currentRevision >= 0L) { "currentRevision must be non-negative" }
      require(message.isNotBlank()) { "message must not be blank" }
    }
  }

  public data class Failed(
    public val reason: EditorSaveFailure,
    public val targetUri: String?,
    public val persistedRevision: Long?,
    public val message: String,
    public val cause: Throwable? = null,
  ) : EditorSaveResult {
    init {
      require(targetUri == null || targetUri.isNotBlank()) { "targetUri must not be blank" }
      require(persistedRevision == null || persistedRevision >= 0L) {
        "persistedRevision must be non-negative"
      }
      require(message.isNotBlank()) { "message must not be blank" }
    }
  }
}

public enum class EditorSaveRejection {
  SESSION_CLOSED,
  DOCUMENT_CLOSED,
  REVISION_CONFLICT,
  TARGET_REQUIRED,
  TARGET_NOT_WRITABLE,
  EXTERNAL_CHANGE_CONFLICT,
  ATOMIC_REPLACEMENT_UNAVAILABLE,
}

/** Classified failures from streaming save and provider operations. */
public enum class EditorSaveFailure {
  IO_FAILURE,
  PERMISSION_DENIED,
  PROVIDER_UNAVAILABLE,
  ENCODING_FAILURE,
  CANCELLED,
  INTEGRITY_FAILURE,
  INTERNAL_FAILURE,
}

/**
 * Optional save capability implemented by sessions backed by a persistence
 * service. This extension keeps the base [EditorSession] contract compatible
 * with sessions whose document is not associated with a writable resource.
 *
 * Implementations must perform streaming writes for large documents and must
 * not materialize the full logical document in memory to satisfy this API.
 */
public interface SaveableEditorSession : EditorSession {
  public suspend fun save(request: EditorSaveRequest): EditorSaveResult
}
