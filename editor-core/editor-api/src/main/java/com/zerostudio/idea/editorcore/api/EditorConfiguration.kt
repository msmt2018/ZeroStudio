package com.zerostudio.idea.editorcore.api

/**
 * Resource limits and cache budgets selected by the host for one editor engine.
 *
 * Values are expressed in bytes or logical UTF-16 code units as named. They are
 * limits, not allocation requests: implementations must enforce them without
 * eagerly reserving the configured memory. The defaults are suitable for an
 * engine expected to edit documents up to the 100 MiB product target.
 */
public data class EditorEngineConfiguration(
  public val maxOpenSessions: Int = 8,
  public val maxResidentPageBytes: Long = 16L * 1024L * 1024L,
  public val preferredPageBytes: Int = 256 * 1024,
  public val maxReadWindowUtf16Units: Int = 64 * 1024,
  public val maxTransactionReplacementUtf16Units: Long = 1024L * 1024L,
  public val maxUndoHistoryBytes: Long = 32L * 1024L * 1024L,
  public val maxConcurrentIoOperations: Int = 2,
) {
  init {
    require(maxOpenSessions > 0) { "maxOpenSessions must be positive" }
    require(maxResidentPageBytes > 0L) { "maxResidentPageBytes must be positive" }
    require(preferredPageBytes > 0) { "preferredPageBytes must be positive" }
    require(preferredPageBytes.toLong() <= maxResidentPageBytes) {
      "preferredPageBytes must not exceed maxResidentPageBytes"
    }
    require(maxReadWindowUtf16Units > 0) { "maxReadWindowUtf16Units must be positive" }
    require(maxTransactionReplacementUtf16Units > 0L) {
      "maxTransactionReplacementUtf16Units must be positive"
    }
    require(maxUndoHistoryBytes >= 0L) { "maxUndoHistoryBytes must not be negative" }
    require(maxConcurrentIoOperations > 0) { "maxConcurrentIoOperations must be positive" }
  }
}

/**
 * Per-session behavior and resource policy.
 *
 * Session options may tighten engine limits but must never increase them.
 * [isReadOnly] is an additional host policy; it cannot make a read-only
 * document writable.
 */
public data class EditorSessionOptions(
  public val isReadOnly: Boolean = false,
  public val enableUndoRedo: Boolean = true,
  public val maxUndoHistoryBytes: Long? = null,
  public val maxTransactionReplacementUtf16Units: Long? = null,
) {
  init {
    require(maxUndoHistoryBytes == null || maxUndoHistoryBytes >= 0L) {
      "maxUndoHistoryBytes must be non-negative"
    }
    require(
      maxTransactionReplacementUtf16Units == null ||
        maxTransactionReplacementUtf16Units > 0L
    ) {
      "maxTransactionReplacementUtf16Units must be positive"
    }
  }

  internal fun validateAgainst(configuration: EditorEngineConfiguration) {
    require(maxUndoHistoryBytes == null || maxUndoHistoryBytes <= configuration.maxUndoHistoryBytes) {
      "session undo budget must not exceed the engine budget"
    }
    require(
      maxTransactionReplacementUtf16Units == null ||
        maxTransactionReplacementUtf16Units <= configuration.maxTransactionReplacementUtf16Units
    ) {
      "session transaction limit must not exceed the engine limit"
    }
    require(!enableUndoRedo || (maxUndoHistoryBytes ?: configuration.maxUndoHistoryBytes) > 0L) {
      "undo/redo requires a positive history budget"
    }
  }
}

/** Structured terminal or recoverable session failure; safe to persist in state snapshots. */
public data class EditorSessionFailure(
  public val code: EditorApiErrorCode,
  public val message: String,
  public val isRecoverable: Boolean,
  public val documentRevision: Long,
) {
  init {
    require(message.isNotBlank()) { "message must not be blank" }
    require(documentRevision >= 0L) { "documentRevision must be non-negative" }
  }
}

/**
 * Lifecycle transition policy shared by engine implementations and API clients.
 * CLOSED is terminal; FAILED may recover only by returning to LOADING or READY.
 */
public fun EditorSessionLifecycle.canTransitionTo(next: EditorSessionLifecycle): Boolean {
  if (this == next) return true
  return when (this) {
    EditorSessionLifecycle.CREATED ->
      next == EditorSessionLifecycle.LOADING ||
        next == EditorSessionLifecycle.READY ||
        next == EditorSessionLifecycle.CLOSING ||
        next == EditorSessionLifecycle.FAILED
    EditorSessionLifecycle.READY ->
      next == EditorSessionLifecycle.LOADING ||
        next == EditorSessionLifecycle.SAVING ||
        next == EditorSessionLifecycle.FAILED ||
        next == EditorSessionLifecycle.CLOSING
    EditorSessionLifecycle.LOADING ->
      next == EditorSessionLifecycle.READY ||
        next == EditorSessionLifecycle.FAILED ||
        next == EditorSessionLifecycle.CLOSING
    EditorSessionLifecycle.SAVING ->
      next == EditorSessionLifecycle.READY ||
        next == EditorSessionLifecycle.FAILED ||
        next == EditorSessionLifecycle.CLOSING
    EditorSessionLifecycle.FAILED ->
      next == EditorSessionLifecycle.LOADING ||
        next == EditorSessionLifecycle.READY ||
        next == EditorSessionLifecycle.CLOSING
    EditorSessionLifecycle.CLOSING -> next == EditorSessionLifecycle.CLOSED
    EditorSessionLifecycle.CLOSED -> false
  }
}
