package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationPlanner
import java.util.Collections
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Coordinates one host viewport request from immutable document snapshot to draw-frame
 * publication. Layout, paint-style resolution and frame assembly remain separate collaborators.
 *
 * The coordinator owns neither the document nor its snapshot. The caller keeps the snapshot lease
 * open until [render] returns. A newer request supersedes and cancels the previous request.
 * Layout reuse is permitted only when the invalidation planner proves the previous geometry is
 * valid for the requested range and constraints.
 */
class EditorViewportFrameCoordinator(
  private val layoutEngine: EditorLayoutEngine,
  private val frameAssembler: EditorDrawFrameAssembler,
  private val onFrame: (EditorDrawFrame) -> Unit,
  private val invalidationPlanner: LayoutInvalidationPlanner = LayoutInvalidationPlanner(),
  private val generationGate: EditorDrawFrameGenerationGate = EditorDrawFrameGenerationGate(),
) : AutoCloseable {
  private val lock = Any()
  private var requestGeneration = 0L
  private var frameGeneration = 0L
  private var activeRequestJob: Job? = null
  private var closed = false

  /**
   * Computes and publishes the newest frame, or returns null when superseded.
   *
   * Layout and bounded snapshot reads run outside the monitor. The publication callback runs
   * inside the short critical section so detach/new requests cannot overtake an accepted frame.
   */
  suspend fun render(request: EditorViewportFrameRequest): EditorDrawFrame? {
    val context = currentCoroutineContext()
    val requestJob = checkNotNull(context[Job]) {
      "Viewport rendering must run in a cancellable coroutine"
    }
    val requestState = synchronized(lock) {
      check(!closed) { "Viewport frame coordinator is closed" }
      requestGeneration = Math.addExact(requestGeneration, 1L)
      val previousJob = activeRequestJob
      activeRequestJob = requestJob
      requestGeneration to previousJob
    }
    val requestId = requestState.first
    val previousJob = requestState.second
    if (previousJob !== requestJob) {
      previousJob?.cancel(CancellationException("Superseded by a newer viewport request"))
    }

    try {
      context.ensureActive()
      val snapshot = request.snapshot
      require(request.visibleRange.end.byteOffset <= snapshot.byteLength) {
        "Requested viewport range exceeds the document snapshot"
      }

      val candidatePrevious = request.previousLayout
      if (candidatePrevious != null && candidatePrevious.documentId == snapshot.documentId) {
        require(candidatePrevious.documentVersion.value <= snapshot.version.value) {
          "Cannot render an older document snapshot over newer layout geometry"
        }
      }
      val previous = candidatePrevious?.takeIf { it.documentId == snapshot.documentId }

      val constraintsChanged = request.constraintsChanged ||
        (previous != null && request.previousConstraints != request.constraints)
      val plan = invalidationPlanner.plan(
        previous = previous,
        targetVersion = snapshot.version,
        changedRanges = request.changedRanges,
        constraintsChanged = constraintsChanged,
      )

      val layout = if (
        previous != null &&
        plan.canReuseGeometry &&
        previous.visibleRange == request.visibleRange
      ) {
        previous.copy(
          documentVersion = snapshot.version,
          documentId = snapshot.documentId,
        )
      } else {
        layoutEngine.layout(snapshot, request.visibleRange, request.constraints)
      }

      context.ensureActive()
      if (!isCurrent(requestId)) return null
      require(layout.documentId == snapshot.documentId) {
        "Layout engine returned geometry for a different or unbound document"
      }
      require(layout.documentVersion == snapshot.version) {
        "Layout engine returned geometry for a stale document version"
      }
      require(layout.visibleRange == request.visibleRange) {
        "Layout engine returned a different viewport byte range"
      }

      val nextFrameGeneration = synchronized(lock) {
        if (closed || requestGeneration != requestId) return null
        frameGeneration = Math.addExact(frameGeneration, 1L)
        frameGeneration
      }
      val frame = frameAssembler.assemble(
        snapshot = snapshot,
        layout = layout,
        viewport = request.viewport,
        generation = nextFrameGeneration,
        selections = request.selections,
        carets = request.carets,
        decorationSnapshot = request.decorationSnapshot,
      )

      context.ensureActive()
      val published = synchronized(lock) {
        if (closed || requestGeneration != requestId) {
          false
        } else if (!generationGate.accept(frame)) {
          false
        } else {
          onFrame(frame)
          true
        }
      }
      return if (published) frame else null
    } finally {
      synchronized(lock) {
        if (activeRequestJob === requestJob) activeRequestJob = null
      }
    }
  }

  /** Cancels in-flight work and resets publication ordering for a newly attached surface. */
  fun detach() {
    val previousJob = synchronized(lock) {
      if (closed) return
      requestGeneration = Math.addExact(requestGeneration, 1L)
      val job = activeRequestJob
      activeRequestJob = null
      generationGate.reset()
      job
    }
    previousJob?.cancel(CancellationException("Editor viewport detached"))
  }

  /** Permanently closes this coordinator and cancels its active viewport request. */
  override fun close() {
    val previousJob = synchronized(lock) {
      if (closed) return
      closed = true
      requestGeneration = Math.addExact(requestGeneration, 1L)
      val job = activeRequestJob
      activeRequestJob = null
      generationGate.reset()
      job
    }
    previousJob?.cancel(CancellationException("Editor viewport frame coordinator closed"))
  }

  private fun isCurrent(requestId: Long): Boolean = synchronized(lock) {
    !closed && requestGeneration == requestId
  }
}

/**
 * Immutable inputs for one viewport-to-frame transaction.
 *
 * Mutable collections are defensively copied before any suspending layout or snapshot operation.
 * Text styling is deliberately owned by [EditorDrawFrameAssembler], while viewport metrics are
 * supplied as the assembler's real [EditorRenderViewport] contract.
 */
class EditorViewportFrameRequest(
  val snapshot: DocumentSnapshot,
  val visibleRange: TextRange,
  val constraints: EditorLayoutConstraints,
  val viewport: EditorRenderViewport,
  val previousLayout: EditorLayoutSnapshot? = null,
  val previousConstraints: EditorLayoutConstraints? = null,
  changedRanges: List<TextRange> = emptyList(),
  val constraintsChanged: Boolean = false,
  selections: List<EditorSelectionRequest> = emptyList(),
  carets: List<EditorCaretRequest> = emptyList(),
  val decorationSnapshot: DecorationStoreSnapshot? = null,
) {
  val changedRanges: List<TextRange> =
    Collections.unmodifiableList(ArrayList(changedRanges))
  val selections: List<EditorSelectionRequest> =
    Collections.unmodifiableList(ArrayList(selections))
  val carets: List<EditorCaretRequest> =
    Collections.unmodifiableList(ArrayList(carets))

  init {
    require(visibleRange.start.byteOffset >= 0L)
    require(visibleRange.end.byteOffset <= snapshot.byteLength) {
      "Requested viewport range exceeds the document snapshot"
    }
  }
}
