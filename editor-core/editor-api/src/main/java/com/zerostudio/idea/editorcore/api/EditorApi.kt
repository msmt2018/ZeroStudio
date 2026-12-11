package com.zerostudio.idea.editorcore.api

import java.io.Closeable
import java.util.UUID

/**
 * Stable entry point exposed by the editor engine to application integrations.
 *
 * Implementations own session creation and service lifetime. API consumers must
 * close sessions they create; closing the engine prevents new sessions.
 */
public interface EditorEngine : Closeable {
  public val engineInfo: EditorEngineInfo

  /** Immutable resource policy applied to sessions created by this engine. */
  public val configuration: EditorEngineConfiguration

  public fun createSession(
    document: EditorDocumentDescriptor,
    options: EditorSessionOptions = EditorSessionOptions(),
  ): EditorSession

  public fun getSession(sessionId: EditorSessionId): EditorSession?

  /** Returns a snapshot of active sessions, not mutable engine internals. */
  public fun sessions(): List<EditorSessionInfo>

  override fun close()
}

/**
 * A document-scoped editing session.
 *
 * [textDocument] is the authoritative document access contract. The descriptor
 * and state are immutable observations and may become stale after edits.
 */
public interface EditorSession : Closeable {
  public val id: EditorSessionId
  public val document: EditorDocumentDescriptor
  public val textDocument: EditorDocumentModel
  public val state: EditorSessionState
  public val options: EditorSessionOptions

  /** Listener registration is scoped to this session; close the returned handle to unregister. */
  public fun addListener(listener: EditorSessionListener): Closeable

  /** Dispatches an operation against the session's current document state. */
  public fun dispatch(operation: EditorOperation): EditorOperationResult

  override fun close()
}

public fun interface EditorSessionListener {
  /** Notifications may be delivered asynchronously; consumers should use revision ordering. */
  public fun onStateChanged(sessionId: EditorSessionId, state: EditorSessionState)
}

@JvmInline
public value class EditorSessionId(public val value: String) {
  public init {
    require(value.isNotBlank()) { "session id must not be blank" }
  }

  public companion object {
    public fun newId(): EditorSessionId = EditorSessionId(UUID.randomUUID().toString())
  }
}

@JvmInline
public value class EditorDocumentId(public val value: String) {
  public init {
    require(value.isNotBlank()) { "document id must not be blank" }
  }
}

public data class EditorDocumentDescriptor(
  public val id: EditorDocumentId,
  public val displayName: String,
  public val uri: String?,
  public val byteLength: Long?,
  public val contentRevision: Long,
) {
  init {
    require(displayName.isNotBlank()) { "displayName must not be blank" }
    require(byteLength == null || byteLength >= 0L) { "byteLength must be non-negative" }
    require(contentRevision >= 0L) { "contentRevision must be non-negative" }
  }
}

public data class EditorEngineInfo(
  public val name: String,
  public val version: String,
  public val apiLevel: Int,
  public val capabilities: Set<EditorCapability>,
) {
  init {
    require(name.isNotBlank())
    require(version.isNotBlank())
    require(apiLevel > 0)
  }
}

public data class EditorSessionInfo(
  public val id: EditorSessionId,
  public val documentId: EditorDocumentId,
  public val state: EditorSessionState,
)
