package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionSelectionToolbar
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

private enum class FloatingToolbarSlot {
    CONTENT,
    TOOLBAR,
}

/**
 * Material 3 Expressive floating selection-action surface.
 *
 * The host supplies a root-local selection rectangle and, when the editor is inset within a larger
 * layout, the root-local viewport rectangle. This template measures the toolbar and performs
 * collision-aware placement itself. It does not inspect pointer coordinates, infer selection
 * geometry from text offsets, mutate selection state, own editor focus, or dispatch actions outside
 * the supplied callback.
 *
 * The content and toolbar are measured in one SubcomposeLayout pass, so the first visible frame is
 * placed correctly without a one-frame jump from an unmeasured toolbar. Selection geometry and
 * viewport bounds must use the same local pixel coordinate system.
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

    SubcomposeLayout(modifier = modifier.clipToBounds()) { constraints ->
        val width = constraints.maxWidth.takeUnless { it == Constraints.Infinity }
            ?: constraints.minWidth
        val height = constraints.maxHeight.takeUnless { it == Constraints.Infinity }
            ?: constraints.minHeight
        require(width > 0 && height > 0) {
            "FloatingSelectionToolbarTemplate requires a bounded, non-zero editor viewport"
        }

        val rootConstraints = Constraints.fixed(width, height)
        val contentPlaceables = subcompose(FloatingToolbarSlot.CONTENT) {
            Box(Modifier.fillMaxSize(), content = content)
        }.map { it.measure(rootConstraints) }

        val toolbarPlaceable = if (visible && anchorBounds != null && snapshot.hasVisibleSelectionAction()) {
            subcompose(FloatingToolbarSlot.TOOLBAR) {
                HorizontalFloatingToolbar(
                    expanded = true,
                    modifier = Modifier.widthIn(max = with(density) { width.toDp() }),
                ) {
                    if (toolbarContent != null) {
                        toolbarContent()
                    } else {
                        ActionSelectionToolbar(
                            snapshot = snapshot,
                            onAction = onAction,
                            iconContent = iconContent,
                        )
                    }
                }
            }.single().measure(
                Constraints(
                    minWidth = 0,
                    maxWidth = width,
                    minHeight = 0,
                    maxHeight = height,
                ),
            )
        } else {
            null
        }

        val placement = if (toolbarPlaceable != null && anchorBounds != null) {
            FloatingSelectionToolbarPositioner.calculate(
                anchorBounds = anchorBounds,
                toolbarSize = IntSize(toolbarPlaceable.width, toolbarPlaceable.height),
                viewportBounds = viewportBounds ?: Rect(0f, 0f, width.toFloat(), height.toFloat()),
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
