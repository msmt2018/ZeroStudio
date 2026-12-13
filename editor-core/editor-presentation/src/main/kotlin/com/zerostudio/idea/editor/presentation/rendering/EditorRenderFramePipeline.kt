package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId

/**
 * Coordinates invalidation, bounded frame work and immutable frame publication for one
 * Compose editor surface.
 *
 * [EditorDrawScheduler] owns dirty-region coalescing and frame requests. [EditorFrameWorkBudget]
 * bounds optional work during the frame callback. [EditorRenderFrameStore] fences the resulting
 * frame against document switches and stale asynchronous producers. The supplied builder owns
 * layout/snapshot access and must return only a complete, bounded [EditorDrawFrame].
 *
 * This class does not read document text, perform layout, dispatch background work or draw pixels.
 * Its frame callback must run on one stable frame thread because the work budget is frame-thread
 * confined.
 */
class EditorRenderFramePipeline(
  requestFrame: (generation: Long) -> Unit,
  maxDirtyRectangles: Int = EditorDrawScheduler.DEFAULT_MAX_DIRTY_RECTANGLES,
  private val frameStore: EditorRenderFrameStore = EditorRenderFrameStore(),
  private val frameBudget: EditorFrameWorkBudget = EditorFrameWorkBudget(),
) {
  private val sessionLock = Any()
  private val scheduler = EditorDrawScheduler(maxDirtyRectangles, requestFrame)

  /** Attaches a document, drops pending work from the previous session and requests its first frame. */
  fun attach(documentId: DocumentId): EditorRenderSession = synchronized(sessionLock) {
    scheduler.cancelPending()
    frameStore.attach(documentId).also {
      scheduler.invalidate()
    }
  }

  /** Adds a dirty region or escalates to a full-frame invalidation when [region] is null. */
  fun invalidate(
    session: EditorRenderSession,
    region: EditorDirtyRegion? = null,
  ): Long = synchronized(sessionLock) {
    check(frameStore.isCurrentSession(session)) { "Cannot invalidate a detached or replaced render session" }
    scheduler.invalidate(region)
  }

  /**
   * Builds and publishes one frame if invalidation is pending.
   *
   * The builder may use [EditorFrameWorkBudget.runRequired] and [EditorFrameWorkBudget.runDeferred]
   * to keep mandatory work visible while postponing expensive optional styling/sampling. A returned
   * frame must carry the consumed invalidation generation. If optional work was deferred, another
   * frame is requested after publication.
   *
   * Returns null when there is no pending invalidation or the session is stale.
   */
  fun renderNextFrame(
    session: EditorRenderSession,
    buildFrame: (
      invalidation: EditorDrawInvalidation,
      budget: EditorFrameWorkBudget,
    ) -> EditorDrawFrame?,
  ): Outcome? {
    val invalidation = synchronized(sessionLock) {
      if (!frameStore.isCurrentSession(session)) return null
      scheduler.consumePendingInvalidation() ?: return null
    }

    frameBudget.beginFrame()
    var candidate: EditorDrawFrame? = null
    var failure: Throwable? = null
    try {
      candidate = buildFrame(invalidation, frameBudget)
    } catch (throwable: Throwable) {
      failure = throwable
    }

    val deferred = frameBudget.finishFrame()
    if (failure == null && candidate != null) {
      if (candidate.generation != invalidation.generation) {
        failure = IllegalArgumentException(
          "Draw frame generation must match the consumed invalidation generation",
        )
      }
    }

    var published = false
    if (failure == null && candidate != null) {
      published = frameStore.publish(session, candidate)
    }

    if (deferred) {
      synchronized(sessionLock) {
        if (frameStore.isCurrentSession(session)) scheduler.invalidate()
      }
    }

    // The consumed invalidation is no longer queued. If frame construction failed, preserve
    // the dirty work and request a new frame for the same still-attached session. A document
    // switch already schedules its own first frame, so stale sessions are never re-armed.
    failure?.let { buildFailure ->
      try {
        synchronized(sessionLock) {
          if (frameStore.isCurrentSession(session)) scheduler.invalidate()
        }
      } catch (retryFailure: Throwable) {
        if (retryFailure !== buildFailure) buildFailure.addSuppressed(retryFailure)
      }
      throw buildFailure
    }

    return Outcome(
      invalidationGeneration = invalidation.generation,
      published = published,
      anotherFrameRequested = deferred,
    )
  }

  /**
   * Prepares a frame from suspendable snapshot/layout work before the Compose draw callback.
   *
   * Unlike [renderNextFrame], this path does not execute the frame-thread-confined work budget:
   * document reads and layout may suspend and must run in a caller-owned preparation coroutine.
   * The draw callback should only read [snapshot] and paint the immutable frame. A failed
   * preparation re-arms the consumed invalidation for the same still-attached session.
   *
   * Returning null means the producer deliberately deferred publication; it must enqueue a
   * concrete later invalidation/readiness signal rather than relying on an implicit busy retry.
   */
  suspend fun prepareNextFrame(
    session: EditorRenderSession,
    buildFrame: suspend (invalidation: EditorDrawInvalidation) -> EditorDrawFrame?,
  ): Outcome? {
    val invalidation = synchronized(sessionLock) {
      if (!frameStore.isCurrentSession(session)) return null
      scheduler.consumePendingInvalidation() ?: return null
    }

    val candidate = try {
      buildFrame(invalidation).also { frame ->
        require(frame == null || frame.generation == invalidation.generation) {
          "Prepared draw frame generation must match the consumed invalidation generation"
        }
      }
    } catch (failure: Throwable) {
      try {
        synchronized(sessionLock) {
          if (frameStore.isCurrentSession(session)) scheduler.invalidate()
        }
      } catch (retryFailure: Throwable) {
        if (retryFailure !== failure) failure.addSuppressed(retryFailure)
      }
      throw failure
    }

    if (candidate == null) {
      return Outcome(
        invalidationGeneration = invalidation.generation,
        published = false,
        anotherFrameRequested = scheduler.hasPendingInvalidation(),
      )
    }
    return Outcome(
      invalidationGeneration = invalidation.generation,
      published = frameStore.publish(session, candidate),
      anotherFrameRequested = scheduler.hasPendingInvalidation(),
    )
  }

  /** Returns the latest immutable frame for [session], or null for stale/unpublished sessions. */
  fun snapshot(session: EditorRenderSession): EditorDrawFrame? =
    frameStore.snapshot(session)

  /** Returns a revisioned state snapshot suitable for an observable host state holder. */
  fun stateSnapshot(session: EditorRenderSession): EditorRenderFrameStore.Snapshot =
    frameStore.stateSnapshot(session)

  /**
   * Registers a push-based observer for [session].
   *
   * The returned observation includes an initial snapshot captured atomically with
   * registration. Notifications may arrive on the thread that publishes or changes the
   * session; observers must keep callbacks short and must not perform layout or drawing.
   */
  fun observe(
    session: EditorRenderSession,
    observer: (EditorRenderFrameStore.Snapshot) -> Unit,
  ): EditorRenderFrameStore.Observation = frameStore.observe(session, observer)

  /** Detaches only the exact active session and cancels any pending invalidation. */
  fun detach(session: EditorRenderSession): Boolean = synchronized(sessionLock) {
    if (!frameStore.detach(session)) return@synchronized false
    scheduler.cancelPending()
    true
  }

  data class Outcome(
    val invalidationGeneration: Long,
    val published: Boolean,
    val anotherFrameRequested: Boolean,
  )
}
