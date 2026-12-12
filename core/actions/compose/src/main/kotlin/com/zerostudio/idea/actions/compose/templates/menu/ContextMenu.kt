package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionContextMenu
import com.zerostudio.idea.actions.compose.catalog.ActionTemplateId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical context-menu variants. Each variant requires both the shared context-menu surface
 * and its target surface, preventing editor, file-tree and tab commands from leaking across hosts.
 */
enum class ContextMenuTemplateKind(
    val templateId: ActionTemplateId,
    val requiredSurfaces: Set<ActionSurface>,
) {
    EDITOR(
        ActionTemplateId("menu.context.editor"),
        setOf(ActionSurface.CONTEXT_MENU),
    ),
    FILE_TREE(
        ActionTemplateId("menu.context.fileTree"),
        setOf(ActionSurface.CONTEXT_MENU, ActionSurface.FILE_TREE),
    ),
    TAB(
        ActionTemplateId("menu.context.tab"),
        setOf(ActionSurface.CONTEXT_MENU, ActionSurface.TAB),
    );

    companion object {
        private val byId = entries.associateBy(ContextMenuTemplateKind::templateId)

        fun fromId(id: ActionTemplateId): ContextMenuTemplateKind? = byId[id]
    }
}

/**
 * Target-scoped Material context menu.
 *
 * Pointer detection, coordinate conversion, selection/caret snapshots and lifecycle are host-owned.
 * This template only anchors the menu to [content], filters actions by the canonical target surfaces,
 * renders the immutable snapshot, and forwards actions and dynamic-page requests to the host.
 */
@Composable
fun ContextMenuTemplate(
    snapshot: ActionTreeSnapshot,
    kind: ContextMenuTemplateKind,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    dismissOnAction: Boolean = true,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    ActionContextMenu(
        snapshot = snapshot,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        onLoadMore = onLoadMore,
        requiredSurfaces = kind.requiredSurfaces - ActionSurface.CONTEXT_MENU,
        dismissOnAction = dismissOnAction,
        shortcutLabel = shortcutLabel,
        header = header,
        footer = footer,
        content = content,
    )
}
