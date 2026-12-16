package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

/**
 * Vertical side selected for a floating selection toolbar.
 *
 * [CLAMPED] means neither preferred side could contain the toolbar, so the positioner chose the
 * side with more available space and clamped the result to the viewport.
 */
enum class SelectionToolbarSide {
    ABOVE,
    BELOW,
    CLAMPED,
}

/** Absolute top-left position in the same local pixel coordinate space as the viewport. */
data class SelectionToolbarPlacement(
    val offset: IntOffset,
    val side: SelectionToolbarSide,
)

/**
 * Collision-aware placement for an editor selection toolbar.
 *
 * The selection and viewport rectangles must be expressed in the same root-local pixel coordinate
 * system. The toolbar is horizontally centered on the visible portion of the selection, prefers
 * the space above it, falls below when the upper side is insufficient, and otherwise uses the side
 * with more room before clamping to the viewport.
 *
 * A null result means the anchor is not visible or the toolbar has not been measured yet.
 */
object FloatingSelectionToolbarPositioner {
    fun calculate(
        anchorBounds: Rect,
        toolbarSize: IntSize,
        viewportBounds: Rect,
        gapPx: Float,
        edgeInsetPx: Float,
    ): SelectionToolbarPlacement? {
        require(gapPx.isFinite() && gapPx >= 0f) { "gapPx must be finite and non-negative" }
        require(edgeInsetPx.isFinite() && edgeInsetPx >= 0f) {
            "edgeInsetPx must be finite and non-negative"
        }
        if (!anchorBounds.isFiniteAndNonEmpty() ||
            !viewportBounds.isFiniteAndNonEmpty() ||
            toolbarSize.width <= 0 ||
            toolbarSize.height <= 0
        ) {
            return null
        }

        val visibleAnchor = anchorBounds.intersect(viewportBounds)
        if (!visibleAnchor.isFiniteAndNonEmpty()) return null

        val minX = viewportBounds.left + edgeInsetPx
        val maxX = viewportBounds.right - edgeInsetPx - toolbarSize.width
        val centeredX = visibleAnchor.center.x - toolbarSize.width / 2f
        val x = if (maxX >= minX) {
            centeredX.coerceIn(minX, maxX)
        } else {
            // The caller should constrain the toolbar to the viewport width. This fallback keeps
            // an oversized toolbar centered rather than producing an invalid coerceIn range.
            viewportBounds.left + (viewportBounds.width - toolbarSize.width) / 2f
        }

        val minY = viewportBounds.top + edgeInsetPx
        val maxY = viewportBounds.bottom - edgeInsetPx - toolbarSize.height
        val aboveY = visibleAnchor.top - gapPx - toolbarSize.height
        val belowY = visibleAnchor.bottom + gapPx

        val side: SelectionToolbarSide
        val y: Float
        when {
            aboveY >= minY -> {
                side = SelectionToolbarSide.ABOVE
                y = aboveY
            }
            belowY <= maxY -> {
                side = SelectionToolbarSide.BELOW
                y = belowY
            }
            else -> {
                side = SelectionToolbarSide.CLAMPED
                val spaceAbove = visibleAnchor.top - minY
                val spaceBelow = viewportBounds.bottom - edgeInsetPx - visibleAnchor.bottom
                val preferred = if (spaceAbove >= spaceBelow) aboveY else belowY
                y = if (maxY >= minY) preferred.coerceIn(minY, maxY) else minY
            }
        }

        return SelectionToolbarPlacement(
            offset = IntOffset(x.roundToInt(), y.roundToInt()),
            side = side,
        )
    }

    private fun Rect.isFiniteAndNonEmpty(): Boolean =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            width > 0f && height > 0f
}
