package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionSelectionToolbar
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import kotlin.math.roundToInt

private enum class FloatingToolbarSlot {
    CONTENT,
    TOOLBAR,
}

private enum class FloatingToolbarSlot {
    CONTENT,
    TOOLBAR,
}

/**
 * Material 3 Expressive floating selection-action surface.
 *
 * The host supplies a root-local selection rectangle and, when the editor is inset within a larger
 * layout, the root-local viewport rectangle. This template measures the toolbar and performs
 * collision-aware placement itself. It does not infer selection geometry from text offsets,
 * inspect pointer coordinates, mutate selection state, own editor focus or dispatch handlers.
 *
 * SubcomposeLayout measures the toolbar and editor content in one pass, avoiding an initial frame
 * at the origin while waiting for a later size callback.
 */
@Composable
fun FloatingSelectionToolbarTemplate(
    snapshot: ActionTreeSnapshot,
    visible: Boolean,
    anchorBounds: Rect?,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    viewportBounds: Rect? = null,
    gap: Dp = 8.dp,
    edgeInset: Dp = 8.dp,
    iconContent: ActionIconContent? = null,
    toolbarContent: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    require(gap >= 0.dp) { "gap must be non-negative" }
    require(edgeInset >= 0.dp) { "edgeInset must be non-negative" }

    val density = LocalDensity.current
    val gapPx = with(density) { gap.toPx() }
    val edgeInsetPx = with(density) { edgeInset.toPx() }

    SubcomposeLayout(modifier = modifier) { constraints ->
        val width = constraints.maxWidth.takeUnless { it == Constraints.Infinity }
            ?: constraints.minWidth
        val height = constraints.maxHeight.takeUnless { it == Constraints.Infinity }
            ?: constraints.minHeight
        require(width > 0 && height > 0) {
            "FloatingSelectionToolbarTemplate requires a bounded, non-zero editor viewport"
        }

        val effectiveViewport = viewportBounds ?: Rect(0f, 0f, width.toFloat(), height.toFloat())
        require(
            effectiveViewport.left.isFinite() && effectiveViewport.top.isFinite() &&
                effectiveViewport.right.isFinite() && effectiveViewport.bottom.isFinite() &&
                effectiveViewport.width > 0f && effectiveViewport.height > 0f &&
                effectiveViewport.left >= 0f && effectiveViewport.top >= 0f &&
                effectiveViewport.right <= width.toFloat() &&
                effectiveViewport.bottom <= height.toFloat()
        ) { "viewportBounds must be a finite, non-empty rectangle inside the toolbar host" }
        val availableWidth = (effectiveViewport.width - edgeInsetPx * 2f).coerceAtLeast(1f)
        val availableHeight = (effectiveViewport.height - edgeInsetPx * 2f).coerceAtLeast(1f)
        val toolbarMaxWidth = availableWidth.roundToInt().coerceIn(1, width)
        val toolbarMaxHeight = availableHeight.roundToInt().coerceIn(1, height)

        val rootConstraints = Constraints.fixed(width, height)
        val contentPlaceables = subcompose(FloatingToolbarSlot.CONTENT) {
            Box(Modifier.fillMaxSize(), content = content)
        }.map { it.measure(rootConstraints) }

        val toolbarPlaceable = if (
            visible && anchorBounds != null && snapshot.hasVisibleSelectionAction()
        ) {
            subcompose(FloatingToolbarSlot.TOOLBAR) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier.widthIn(max = with(density) { toolbarMaxWidth.toDp() }),
                ) {
                    ActionSelectionToolbar(
                        snapshot = snapshot,
                        onAction = onAction,
                        iconContent = iconContent,
                    )
                }
            }.single().measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = toolbarMaxWidth,
                    minHeight = 0,
                    maxHeight = toolbarMaxHeight,
                ),
            )
        } else {
            null
        }

        val placement = if (toolbarPlaceable != null && anchorBounds != null) {
            FloatingSelectionToolbarPositioner.calculate(
                anchorBounds = anchorBounds,
                toolbarSize = IntSize(toolbarPlaceable.width, toolbarPlaceable.height),
                viewportBounds = effectiveViewport,
                gapPx = gapPx,
                edgeInsetPx = edgeInsetPx,
            )
        } else {
            null
        }

        layout(width, height) {
            contentPlaceables.forEach { it.place(0, 0) }
            if (toolbarPlaceable != null && placement != null) {
                toolbarPlaceable.place(placement.offset.x, placement.offset.y)
            }
        }
    }
}

private fun ActionTreeSnapshot.hasVisibleSelectionAction(): Boolean {
    fun contains(nodes: List<ResolvedActionTreeNode>): Boolean = nodes.any { node ->
        when (node) {
            is ResolvedActionTreeNode.Action ->
                node.state.visible && ActionSurface.SELECTION_TOOLBAR in node.definition.surfaces
            is ResolvedActionTreeNode.Group -> contains(node.children)
            is ResolvedActionTreeNode.Submenu -> contains(node.children)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> false
        }
    }
    return contains(nodes)
}
