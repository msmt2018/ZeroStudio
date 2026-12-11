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

  public fun createSession(document: EditorDocumentDescriptor): EditorSession

  public fun getSession(sessionId: EditorSessionId): EditorSession?

  public fun sessions(): List<EditorSessionInfo>

  override fun close()
}

public interface EditorSession : Closeable {
  public val id: EditorSessionId
  public val document: EditorDocumentDescriptor
  public val state: EditorSessionState

  public fun addListener(listener: EditorSessionListener): Closeable
  public fun dispatch(operation: EditorOperation): EditorOperationResult

  override fun close()
}

public fun interface EditorSessionListener {
  public fun onStateChanged(sessionId: EditorSessionId, state: EditorSessionState)
}

@JvmInline
public value class EditorSessionId(public val value: String) {
  public companion object {
    public fun newId(): EditorSessionId = EditorSessionId(UUID.randomUUID().toString())
  }
}

@JvmInline
public value class EditorDocumentId(public val value: String)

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
