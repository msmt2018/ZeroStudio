package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.model.DocumentVersion

/**
 * Connects the authoritative document commit stream to one attached rendering session.
 *
 * EditorDocument listeners are invoked only after a successful commit and outside the
 * document mutation lock. This binding therefore invalidates the renderer from committed
 * facts, never from an edit request or a speculative UI action. The renderer deliberately
 * escalates byte ranges to a full-frame invalidation: converting document ranges to pixel
 * rectangles requires the current layout snapshot and belongs to the viewport coordinator.
 *
 * Registration is race-safe. A commit delivered between listener registration and the
 * initial version read is coalesced and compared with that baseline, so no committed change
 * can be lost and no already-included change causes a redundant invalidation.
 *
 * The binding owns only its DocumentChangeSubscription. It does not own the document,
 * render pipeline, session, coroutine scope, or host lifecycle.
 */
class EditorDocumentRenderBinding private constructor(
  private val document: EditorDocument,
  private val pipeline: EditorRenderFramePipeline,
  private val session: EditorRenderSession,
  private val onFailure: (Exception) -> Unit,
) : AutoCloseable {
  private val lock = Any()
  private var subscription: DocumentChangeSubscription? = null
  private var initialized = false
  private var closed = false
  private var lastObservedVersion: DocumentVersion? = null
  private var pendingVersion: DocumentVersion? = null

  /** Latest committed document version observed by this binding, when initialized. */
  val observedVersion: DocumentVersion?
    get() = synchronized(lock) { lastObservedVersion }

  private fun start() {
    require(document.id == session.documentId) {
      "Document and render session identities must match"
    }

    val registered = document.addChangeListener(
      DocumentChangeListener(::onDocumentChanged),
    )
    val closeImmediately = synchronized(lock) {
      if (closed) {
        true
      } else {
        subscription = registered
        false
      }
    }
    if (closeImmediately) {
      registered.close()
      return
    }

    try {
      // Read after registration. A concurrent callback is held in pendingVersion until
      // this baseline is installed, then compared against the captured version.
      val baseline = document.version
      val invalidate = synchronized(lock) {
        if (closed) return
        lastObservedVersion = baseline
        initialized = true
        val pending = pendingVersion
        pendingVersion = null
        if (pending != null && pending.value > baseline.value) {
          lastObservedVersion = pending
          true
        } else {
          false
        }
      }
      if (invalidate) invalidateCurrentSession()
    } catch (failure: Exception) {
      close()
      throw failure
    }
  }

  private fun onDocumentChanged(change: EditResult) {
    if (change.documentId != session.documentId) {
      reportFailure(
        IllegalArgumentException(
          "Document listener emitted a change for a different DocumentId",
        ),
      )
      return
    }

    val shouldInvalidate = synchronized(lock) {
      if (closed) {
        false
      } else if (!initialized) {
        val pending = pendingVersion
        if (pending == null || change.newVersion.value > pending.value) {
          pendingVersion = change.newVersion
        }
        false
      } else {
        val observed = lastObservedVersion
        if (observed != null && change.newVersion.value <= observed.value) {
          false
        } else {
          lastObservedVersion = change.newVersion
          true
        }
      }
    }

    if (shouldInvalidate) invalidateCurrentSession()
  }

  private fun invalidateCurrentSession() {
    try {
      pipeline.invalidate(session)
    } catch (failure: Exception) {
      reportFailure(failure)
    }
  }

  private fun reportFailure(failure: Exception) {
    onFailure(failure)
  }

  /**
   * Stops future listener admission and releases the listener registration.
   *
   * A callback already admitted by EditorDocument may finish concurrently with close,
   * matching the document listener contract. Closing this binding never closes the document.
   */
  override fun close() {
    val registered = synchronized(lock) {
      if (closed) return
      closed = true
      pendingVersion = null
      subscription.also { subscription = null }
    }
    registered?.close()
  }

  companion object {
    /**
     * Registers a binding for [session]. The document must be the exact document attached
     * to the session; callers should close the returned binding before detaching the session.
     */
    fun bind(
      document: EditorDocument,
      pipeline: EditorRenderFramePipeline,
      session: EditorRenderSession,
      onFailure: (Exception) -> Unit = {},
    ): EditorDocumentRenderBinding {
      val binding = EditorDocumentRenderBinding(document, pipeline, session, onFailure)
      binding.start()
      return binding
    }
  }
}
