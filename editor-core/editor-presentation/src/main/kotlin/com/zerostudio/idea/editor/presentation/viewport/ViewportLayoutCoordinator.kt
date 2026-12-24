package com.zerostudio.idea.editor.presentation.viewport

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationPlan
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationPlanner

data class ViewportLayoutResult(
  val layout: EditorLayoutSnapshot,
  val invalidation: LayoutInvalidationPlan,
  val reusedGeometry: Boolean,
)

/**
 * Coordinates version-fenced layout reuse and bounded relayout for one viewport.
 * Geometry reuse requires the host-supplied DocumentId and exact requested byte window to match
 * the previous layout, and the invalidation planner to prove all committed changes are outside it.
 */
class ViewportLayoutCoordinator(
  private val layoutEngine: EditorLayoutEngine,
  private val invalidationPlanner: LayoutInvalidationPlanner = LayoutInvalidationPlanner(),
) {
  suspend fun layout(
    snapshot: DocumentSnapshot,
    requestedRange: TextRange,
    constraints: EditorLayoutConstraints,
    previousDocumentId: DocumentId? = null,
    previousLayout: EditorLayoutSnapshot? = null,
    changedRanges: List<TextRange> = emptyList(),
    constraintsChanged: Boolean = false,
  ): ViewportLayoutResult {
    require(requestedRange.end.byteOffset <= snapshot.byteLength) {
      "Requested viewport range exceeds the snapshot byte length"
    }
    val reusablePrevious = previousLayout?.takeIf {
      previousDocumentId == snapshot.documentId && it.visibleRange == requestedRange
    }
    val invalidation = invalidationPlanner.plan(
      reusablePrevious, snapshot.version, changedRanges, constraintsChanged,
    )

    if (!invalidation.requiresLayout && invalidation.canReuseGeometry) {
      val previous = requireNotNull(reusablePrevious)
      return ViewportLayoutResult(previous.copy(documentVersion = snapshot.version), invalidation, true)
    }

    // For the same viewport, an edit may require layout from the earliest affected byte through
    // the viewport end. For a moved viewport, reusablePrevious is null and requestedRange wins.
    val targetRange = (invalidation.invalidatedRange ?: requestedRange).clampTo(snapshot.byteLength)
    val measured = layoutEngine.layout(snapshot, targetRange, constraints)
    check(measured.documentVersion == snapshot.version) {
      "Layout engine returned a stale or foreign document version"
    }
    return ViewportLayoutResult(measured, invalidation, false)
  }

  private fun TextRange.clampTo(byteLength: Long): TextRange {
    val startOffset = start.byteOffset.coerceAtMost(byteLength)
    val endOffset = end.byteOffset.coerceAtMost(byteLength).coerceAtLeast(startOffset)
    return TextRange(TextOffset(startOffset), TextOffset(endOffset))
  }
}
