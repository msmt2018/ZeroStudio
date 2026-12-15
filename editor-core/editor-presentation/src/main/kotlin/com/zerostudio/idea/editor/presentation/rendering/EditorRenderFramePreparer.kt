package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Builds complete visible frames from the authoritative document snapshot and layout engine.
 *
 * Preparation is suspendable and must be invoked from a caller-owned coroutine, never directly
 * inside DrawScope. Each attempt acquires exactly one immutable snapshot, measures the requested
 * viewport against that same snapshot version, reads only bounded visible glyph runs through the
 * assembler, and closes the snapshot lease in all success/failure/cancellation paths.
 *
 * The document version is checked again after assembly. If a commit raced the preparation, the
 * stale candidate is discarded and a fresh invalidation is queued. The renderer therefore never
 * publishes a frame known to be behind the current document at the preparation boundary.
 */
class EditorRenderFramePreparer(
  private val document: EditorDocument,
  private val layoutEngine: EditorLayoutEngine,
  private val frameAssembler: EditorDrawFrameAssembler,
  private val pipeline: EditorRenderFramePipeline,
  private val decorationSnapshotProvider: ((DocumentId, DocumentVersion) -> DecorationStoreSnapshot?)? = null,
) {
  suspend fun prepare(
    session: EditorRenderSession,
    visibleRange: TextRange,
    constraints: EditorLayoutConstraints,
    viewport: EditorRenderViewport,
    selections: List<EditorSelectionRequest> = emptyList(),
    carets: List<EditorCaretRequest> = emptyList(),
    reusableLayout: EditorLayoutSnapshot? = null,
    onLayoutPrepared: ((EditorLayoutSnapshot) -> Unit)? = null,
  ): EditorRenderFramePipeline.Outcome? {
    require(document.id == session.documentId) {
      "Document and render session identities must match"
    }

    return pipeline.prepareNextFrame(session) { invalidation ->
      val snapshot = document.snapshot()
      try {
        require(snapshot.documentId == session.documentId) {
          "Snapshot and render session identities must match"
        }
        val layout = reusableLayout?.also {
          require(it.documentVersion == snapshot.version) {
            "Reusable layout and document snapshot versions must match"
          }
          require(it.visibleRange == visibleRange) {
            "Reusable layout must describe the requested visible range"
          }
        } ?: layoutEngine.layout(snapshot, visibleRange, constraints)
        val decorationSnapshot = decorationSnapshotProvider?.invoke(
          snapshot.documentId,
          snapshot.version,
        )
        val frame = frameAssembler.assemble(
          snapshot = snapshot,
          layout = layout,
          viewport = viewport,
          generation = invalidation.generation,
          selections = selections,
          carets = carets,
          decorationSnapshot = decorationSnapshot,
        )

        if (document.version != snapshot.version) {
          // A listener normally queues this invalidation. This explicit fence also covers
          // callers that have not installed EditorDocumentRenderBinding yet.
          pipeline.invalidate(session)
          null
        } else {
          // Installation is version-fenced by the viewport coordinator. If a commit races
          // this callback, either the older layout is rejected or the subsequent receipt
          // invalidates it; it can never replace geometry for a newer document version.
          onLayoutPrepared?.invoke(layout)
          frame
        }
      } finally {
        snapshot.close()
      }
    }
  }
}
