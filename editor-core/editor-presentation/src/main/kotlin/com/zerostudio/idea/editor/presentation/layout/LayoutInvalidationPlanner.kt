package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Computes the smallest safe viewport relayout range after a committed document change.
 *
 * Changed ranges use the post-commit canonical UTF-8 byte coordinate space. The planner does
 * not transform offsets or mutate cached snapshots. A change before or inside the visible
 * range invalidates from the earliest affected byte through the viewport end because line
 * breaks and byte-length changes can shift every following visual row. Changes strictly after
 * the viewport cannot alter its byte positions or geometry and may reuse geometry after the
 * caller rebinds it to the new document version.
 */
class LayoutInvalidationPlanner {
  companion object {
    const val MAX_CHANGED_RANGES = 4096
  }

  fun plan(
    previous: EditorLayoutSnapshot?,
    targetVersion: DocumentVersion,
    changedRanges: List<TextRange>,
    constraintsChanged: Boolean = false,
  ): LayoutInvalidationPlan {
    if (previous == null) {
      return LayoutInvalidationPlan(
        sourceVersion = null,
        targetVersion = targetVersion,
        visibleRange = null,
        invalidatedRange = null,
        requiresLayout = true,
        canReuseGeometry = false,
        reason = LayoutInvalidationReason.INITIAL_LAYOUT,
      )
    }

    val sourceVersion = previous.documentVersion
    require(targetVersion.value >= sourceVersion.value) {
      "Layout invalidation cannot target an older document version"
    }
    val visible = previous.visibleRange
    if (constraintsChanged) {
      return full(previous, targetVersion, LayoutInvalidationReason.CONSTRAINTS_CHANGED)
    }
    if (sourceVersion == targetVersion) {
      return if (changedRanges.isEmpty()) {
        LayoutInvalidationPlan(
          sourceVersion, targetVersion, visible, null,
          requiresLayout = false,
          canReuseGeometry = true,
          reason = LayoutInvalidationReason.UNCHANGED,
        )
      } else {
        full(previous, targetVersion, LayoutInvalidationReason.INCONSISTENT_CHANGE_VERSION)
      }
    }
    if (changedRanges.isEmpty()) {
      return full(previous, targetVersion, LayoutInvalidationReason.UNKNOWN_CHANGE_RANGE)
    }
    if (changedRanges.size > MAX_CHANGED_RANGES) {
      return full(previous, targetVersion, LayoutInvalidationReason.TOO_MANY_CHANGED_RANGES)
    }

    val firstAffectingOffset = changedRanges.asSequence()
      .filter { it.start.byteOffset <= visible.end.byteOffset }
      .minOfOrNull { it.start.byteOffset }

    if (firstAffectingOffset == null) {
      return LayoutInvalidationPlan(
        sourceVersion = sourceVersion,
        targetVersion = targetVersion,
        visibleRange = visible,
        invalidatedRange = null,
        requiresLayout = false,
        canReuseGeometry = true,
        reason = LayoutInvalidationReason.CHANGES_AFTER_VIEWPORT,
      )
    }

    if (firstAffectingOffset >= visible.end.byteOffset) {
      // A change exactly at the half-open viewport end can still extend the last visible
      // logical line, so invalidate the complete viewport rather than returning an empty tail.
      return full(previous, targetVersion, LayoutInvalidationReason.CHANGE_AT_VIEWPORT_END)
    }
    val invalidationStart = minOf(firstAffectingOffset, visible.start.byteOffset)
    val affected = TextRange(
      start = com.zerostudio.idea.editor.api.model.TextOffset(invalidationStart),
      end = visible.end,
    )
    return LayoutInvalidationPlan(
      sourceVersion = sourceVersion,
      targetVersion = targetVersion,
      visibleRange = visible,
      invalidatedRange = affected,
      requiresLayout = true,
      canReuseGeometry = false,
      reason = if (firstAffectingOffset < visible.start.byteOffset) {
        LayoutInvalidationReason.CHANGE_BEFORE_VIEWPORT
      } else {
        LayoutInvalidationReason.CHANGE_IN_VIEWPORT
      },
    )
  }

  private fun full(
    previous: EditorLayoutSnapshot,
    targetVersion: DocumentVersion,
    reason: LayoutInvalidationReason,
  ) = LayoutInvalidationPlan(
    sourceVersion = previous.documentVersion,
    targetVersion = targetVersion,
    visibleRange = previous.visibleRange,
    invalidatedRange = previous.visibleRange,
    requiresLayout = true,
    canReuseGeometry = false,
    reason = reason,
  )
}

data class LayoutInvalidationPlan(
  val sourceVersion: DocumentVersion?,
  val targetVersion: DocumentVersion,
  val visibleRange: TextRange?,
  val invalidatedRange: TextRange?,
  val requiresLayout: Boolean,
  val canReuseGeometry: Boolean,
  val reason: LayoutInvalidationReason,
) {
  init {
    require((sourceVersion == null) == (reason == LayoutInvalidationReason.INITIAL_LAYOUT))
    require(!requiresLayout || !canReuseGeometry)
    require(invalidatedRange == null || visibleRange != null)
  }
}

enum class LayoutInvalidationReason {
  INITIAL_LAYOUT,
  UNCHANGED,
  CONSTRAINTS_CHANGED,
  UNKNOWN_CHANGE_RANGE,
  INCONSISTENT_CHANGE_VERSION,
  CHANGES_AFTER_VIEWPORT,
  CHANGE_BEFORE_VIEWPORT,
  CHANGE_IN_VIEWPORT,
  CHANGE_AT_VIEWPORT_END,
  TOO_MANY_CHANGED_RANGES,
}
