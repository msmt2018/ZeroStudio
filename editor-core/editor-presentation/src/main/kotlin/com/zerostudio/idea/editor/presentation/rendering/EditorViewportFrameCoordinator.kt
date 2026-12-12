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
 * publication.
 *
 * The coordinator owns neither the document nor its snapshot. The caller must keep [snapshot]
 * open until [render] returns. A newer request supersedes and cancels the previous request;
 * [detach] cancels pending work and resets publication ordering for a newly attached surface.
 *
 * Layout geometry is reused only when the invalidation planner proves that the edit is strictly
 * after the previous visible range (or the document version is unchanged), the requested range
 * is identical, and the caller confirms that layout constraints are unchanged. All other cases
 * are laid out again from the supplied snapshot.
 *
 * Frame generations are monotonic for this coordinator's lifetime. They are intentionally
 * independent of document versions because viewport/style changes can publish multiple frames
 * for one document version.
 */
class EditorViewportFrameCoordinator(
  private val layoutEngine: EditorLayoutEngine,
  private val onFrame: (EditorDrawFrame) -> Unit,
  private val invalidationPlanner: LayoutInvalidationPlanner = LayoutInvalidationPlanner(),
  private val frameAssembler: EditorDrawFrameAssembler = EditorDrawFrameAssembler(),
  private val generationGate: EditorDrawFrameGenerationGate = EditorDrawFrameGenerationGate(),
) : AutoCloseable {
  private val lock = Any()
  private var requestGeneration = 0L
  private var frameGeneration = 0L
  private var activeRequestJob: Job? = null
  private var closed = false

  /**
   * Computes and publishes the newest frame, or returns null when this request was superseded.
   *
   * Cancellation is propagated unchanged. Layout, snapshot reads and frame assembly all execute
   * outside the coordinator monitor. The short, non-blocking publication callback executes under
   * the monitor so a concurrent request/detach cannot overtake the accepted frame.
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

      val canReuse = previous != null &&
        plan.canReuseGeometry &&
        previous.visibleRange == request.visibleRange
      val layout = if (canReuse) {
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
        style = request.frameStyle,
        generation = nextFrameGeneration,
        textPaintResolver = request.textPaintResolver,
        gutterMarkersByLogicalLine = request.gutterMarkersByLogicalLine,
        selectionBackgrounds = request.selectionBackgrounds,
        carets = request.carets,
        decorations = request.decorations,
        whitespaceMarks = request.whitespaceMarks,
        indentGuides = request.indentGuides,
        errorStripe = request.errorStripe,
        inlineWidgets = request.inlineWidgets,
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

  /** Cancels in-flight layout/assembly and clears the frame gate for a new surface attachment. */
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
 * Collection inputs are defensively copied at construction so callers cannot mutate overlays
 * while layout or bounded snapshot reads are suspended.
 */
class EditorViewportFrameRequest(
  val snapshot: DocumentSnapshot,
  val visibleRange: TextRange,
  val constraints: EditorLayoutConstraints,
  val frameStyle: EditorDrawFrameStyle,
  val previousLayout: EditorLayoutSnapshot? = null,
  val previousConstraints: EditorLayoutConstraints? = null,
  changedRanges: List<TextRange> = emptyList(),
  val constraintsChanged: Boolean = false,
  val textPaintResolver: EditorDrawTextPaintResolver =
    EditorDrawTextPaintResolver { EditorDrawTextPaint() },
  gutterMarkersByLogicalLine: Map<Long, List<EditorGutterMarker>> = emptyMap(),
  selectionBackgrounds: List<EditorDrawRect> = emptyList(),
  carets: List<EditorCaretGeometry> = emptyList(),
  decorations: List<EditorDecorationGeometry> = emptyList(),
  whitespaceMarks: List<EditorWhitespaceMark> = emptyList(),
  indentGuides: List<EditorDrawRect> = emptyList(),
  val errorStripe: EditorErrorStripeGeometry? = null,
  inlineWidgets: List<EditorInlineWidgetGeometry> = emptyList(),
) {
  val changedRanges: List<TextRange> =
    Collections.unmodifiableList(ArrayList(changedRanges))
  val gutterMarkersByLogicalLine: Map<Long, List<EditorGutterMarker>> =
    Collections.unmodifiableMap(
      gutterMarkersByLogicalLine.mapValues { (_, markers) ->
        Collections.unmodifiableList(ArrayList(markers))
      },
    )
  val selectionBackgrounds: List<EditorDrawRect> =
    Collections.unmodifiableList(ArrayList(selectionBackgrounds))
  val carets: List<EditorCaretGeometry> = Collections.unmodifiableList(ArrayList(carets))
  val decorations: List<EditorDecorationGeometry> =
    Collections.unmodifiableList(ArrayList(decorations))
  val whitespaceMarks: List<EditorWhitespaceMark> =
    Collections.unmodifiableList(ArrayList(whitespaceMarks))
  val indentGuides: List<EditorDrawRect> =
    Collections.unmodifiableList(ArrayList(indentGuides))
  val inlineWidgets: List<EditorInlineWidgetGeometry> =
    Collections.unmodifiableList(ArrayList(inlineWidgets))

  init {
    require(visibleRange.end.byteOffset <= snapshot.byteLength) {
      "Requested viewport range exceeds the document snapshot"
    }
  }
}
