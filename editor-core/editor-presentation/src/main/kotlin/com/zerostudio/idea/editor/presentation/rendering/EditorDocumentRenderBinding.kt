package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.presentation.layout.EditorViewportLayoutCoordinator

/**
 * Connects the authoritative document commit stream to one attached rendering session.
 *
 * EditorDocument listeners are invoked only after a successful commit and outside the
 * document mutation lock. This binding invalidates from committed facts, never from an edit
 * request or speculative UI action. Byte ranges are escalated to frame invalidation here;
 * when a viewport coordinator is supplied, it also computes whether existing visible layout
 * geometry can be safely reused for the committed version.
 *
 * Registration is race-safe. A commit delivered between listener registration and the
 * baseline version read is retained as a complete receipt and processed after the baseline is
 * installed. If multiple commits raced registration, a version gap is detected by the viewport
 * coordinator and incremental geometry reuse is rejected conservatively.
 *
 * The binding owns only its DocumentChangeSubscription. It does not own the document,
 * render pipeline, session, viewport coordinator, coroutine scope, or host lifecycle.
 */
class EditorDocumentRenderBinding private constructor(
  private val document: EditorDocument,
  private val pipeline: EditorRenderFramePipeline,
  private val session: EditorRenderSession,
  private val onFailure: (Exception) -> Unit,
  private val viewportLayoutCoordinator: EditorViewportLayoutCoordinator?,
  private val onLayoutInvalidation: (EditorViewportLayoutCoordinator.Decision) -> Unit,
) : AutoCloseable {
  private val lock = Any()
  private var subscription: DocumentChangeSubscription? = null
  private var initialized = false
  private var closed = false
  private var lastObservedVersion: DocumentVersion? = null
  private var pendingChange: EditResult? = null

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
      // Read after registration. A concurrent callback is retained until this baseline is
      // installed, then replayed as a complete commit receipt rather than just a version.
      val baseline = document.version
      val pending = synchronized(lock) {
        if (closed) return
        lastObservedVersion = baseline
        initialized = true
        pendingChange.also { pendingChange = null }
          ?.takeIf { it.newVersion.value > baseline.value }
          ?.also { lastObservedVersion = it.newVersion }
      }
      viewportLayoutCoordinator?.advanceBaseline(baseline)
      if (pending != null) {
        processAcceptedChange(pending)
      } else {
        // Listener registration does not replay historical commits. If this binding is
        // attached after a commit, compare the captured baseline with the currently retained
        // frame so an already-committed change cannot leave stale pixels on screen.
        val currentFrame = pipeline.snapshot(session)
        if (currentFrame == null ||
          currentFrame.documentVersion.value < baseline.value
        ) {
          invalidateCurrentSession()
        }
      }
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

    val accepted = synchronized(lock) {
      if (closed) {
        false
      } else if (!initialized) {
        val pending = pendingChange
        if (pending == null || change.newVersion.value > pending.newVersion.value) {
          pendingChange = change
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

    if (accepted) processAcceptedChange(change)
  }

  private fun processAcceptedChange(change: EditResult) {
    val coordinator = viewportLayoutCoordinator
    if (coordinator != null) {
      try {
        coordinator.onDocumentChanged(change)?.let(onLayoutInvalidation)
      } catch (failure: Exception) {
        reportFailure(failure)
      }
    }
    invalidateCurrentSession()
  }

  private fun invalidateCurrentSession() {
    try {
      pipeline.invalidate(session)
    } catch (failure: Exception) {
      reportFailure(failure)
    }
  }

  private fun reportFailure(failure: Exception) {
    try {
      onFailure(failure)
    } catch (reportingFailure: Exception) {
      if (reportingFailure !== failure) failure.addSuppressed(reportingFailure)
    }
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
      pendingChange = null
      subscription.also { subscription = null }
    }
    registered?.close()
  }

  companion object {
    /**
     * Registers a binding for [session]. The document must be the exact document attached
     * to the session; callers should close the returned binding before detaching the session.
     *
     * When [viewportLayoutCoordinator] is supplied, committed receipts also produce a
     * version-aware layout invalidation decision. The callback executes on the document
     * listener thread and must not perform layout or drawing.
     */
    fun bind(
      document: EditorDocument,
      pipeline: EditorRenderFramePipeline,
      session: EditorRenderSession,
      onFailure: (Exception) -> Unit = {},
      viewportLayoutCoordinator: EditorViewportLayoutCoordinator? = null,
      onLayoutInvalidation: (EditorViewportLayoutCoordinator.Decision) -> Unit = {},
    ): EditorDocumentRenderBinding {
      val binding = EditorDocumentRenderBinding(
        document = document,
        pipeline = pipeline,
        session = session,
        onFailure = onFailure,
        viewportLayoutCoordinator = viewportLayoutCoordinator,
        onLayoutInvalidation = onLayoutInvalidation,
      )
      binding.start()
      return binding
    }
  }
}
