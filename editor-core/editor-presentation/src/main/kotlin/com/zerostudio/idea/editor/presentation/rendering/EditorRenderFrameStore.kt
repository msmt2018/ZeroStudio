package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * A single-editor, bounded hand-off point for immutable visible render frames.
 *
 * The store retains at most one [EditorDrawFrame]. A session token fences asynchronous
 * layout/render producers after document switches or surface re-attachment. Within one
 * session, document versions must be monotonic and frame generations must increase for
 * repeated frames of the same document version.
 *
 * The store does not own document text, layout, scheduling, Compose state, or lifecycle.
 * Its host attaches/detaches the session and publishes frames produced from bounded
 * snapshots. Consumers should take a snapshot during the draw phase and never retain it
 * beyond the frame they are rendering.
 */
class EditorRenderFrameStore {
  private val lock = Any()
  private var nextSessionGeneration = 0L
  private var activeSession: EditorRenderSession? = null
  private var latestFrame: EditorDrawFrame? = null

  /**
   * Starts a fresh rendering session for [documentId], invalidating every previous token
   * and dropping the prior frame so a different document cannot flash stale content.
   */
  fun attach(documentId: DocumentId): EditorRenderSession = synchronized(lock) {
    nextSessionGeneration = Math.addExact(nextSessionGeneration, 1L)
    EditorRenderSession(documentId, nextSessionGeneration).also {
      activeSession = it
      latestFrame = null
    }
  }

  /**
   * Publishes a complete immutable frame if its session and revision are still current.
   *
   * Returns false for detached/replaced sessions, regressing document versions, or
   * duplicate/regressing frame generations at the same document version.
   */
  fun publish(session: EditorRenderSession, frame: EditorDrawFrame): Boolean = synchronized(lock) {
    if (activeSession !== session) return@synchronized false
    if (frame.documentId != session.documentId) return@synchronized false

    val current = latestFrame
    if (current != null) {
      val candidateVersion = frame.documentVersion.value
      val currentVersion = current.documentVersion.value
      if (candidateVersion < currentVersion) return@synchronized false
      if (candidateVersion == currentVersion && frame.generation <= current.generation) {
        return@synchronized false
      }
    }

    latestFrame = frame
    true
  }

  /** Returns true only for the exact attachment token currently owned by this store. */
  fun isCurrentSession(session: EditorRenderSession): Boolean = synchronized(lock) {
    activeSession === session
  }

  /** Returns the current frame only to the session that owns it. */
  fun snapshot(session: EditorRenderSession): EditorDrawFrame? = synchronized(lock) {
    if (activeSession != session) null else latestFrame
  }

  /**
   * Ends [session] and releases its retained frame. A stale detach cannot detach a newer
   * session, which is important when close/reopen callbacks race.
   */
  fun detach(session: EditorRenderSession): Boolean = synchronized(lock) {
    if (activeSession != session) return@synchronized false
    activeSession = null
    latestFrame = null
    true
  }

  /** Bounded state useful for diagnostics and deterministic lifecycle tests. */
  fun statistics(): Statistics = synchronized(lock) {
    Statistics(
      isAttached = activeSession != null,
      documentId = activeSession?.documentId,
      sessionGeneration = activeSession?.generation,
      hasFrame = latestFrame != null,
      documentVersion = latestFrame?.documentVersion,
      frameGeneration = latestFrame?.generation,
    )
  }

  data class Statistics(
    val isAttached: Boolean,
    val documentId: DocumentId?,
    val sessionGeneration: Long?,
    val hasFrame: Boolean,
    val documentVersion: DocumentVersion?,
    val frameGeneration: Long?,
  )
}

/** Opaque identity for one attachment of a document to an editor rendering surface. */
class EditorRenderSession internal constructor(
  val documentId: DocumentId,
  val generation: Long,
) {
  init {
    require(generation > 0L)
  }
}
