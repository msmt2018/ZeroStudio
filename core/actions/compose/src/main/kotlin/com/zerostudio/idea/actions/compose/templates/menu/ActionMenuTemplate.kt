package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionDropdownMenu
import com.zerostudio.idea.actions.compose.catalog.ActionTemplateId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Supported dropdown-template contracts.
 *
 * The IDs are the canonical IDs from MATERIAL3_COMPONENT_CATALOG_AND_TEMPLATES.md §5.1.
 * This type deliberately excludes context, navigation and command templates, which have
 * different anchoring, focus and lifecycle contracts.
 */
enum class ActionMenuTemplateKind(
    val templateId: ActionTemplateId,
    val dismissOnAction: Boolean,
    internal val requiredPresentationKind: ActionPresentationKind? = null,
) {
    STANDARD(
        ActionTemplateId("menu.dropdown.standard"),
        dismissOnAction = true,
    ),
    GROUPED(
        ActionTemplateId("menu.dropdown.grouped"),
        dismissOnAction = true,
    ),
    ICON_TEXT(
        ActionTemplateId("menu.dropdown.iconText"),
        dismissOnAction = true,
    ),
    CHECKBOX(
        ActionTemplateId("menu.dropdown.checkbox"),
        dismissOnAction = false,
        requiredPresentationKind = ActionPresentationKind.CHECKBOX_MENU_ITEM,
    ),
    RADIO(
        ActionTemplateId("menu.dropdown.radio"),
        dismissOnAction = true,
        requiredPresentationKind = ActionPresentationKind.RADIO_MENU_ITEM,
    ),
    NESTED(
        ActionTemplateId("menu.dropdown.nested"),
        dismissOnAction = true,
    );

    companion object {
        private val byId = entries.associateBy(ActionMenuTemplateKind::templateId)

        fun fromId(id: ActionTemplateId): ActionMenuTemplateKind? = byId[id]
    }
}

/**
 * Production dropdown-template renderer over an immutable resolved Action tree.
 *
 * Checkbox templates keep the menu open after dispatch so the host can publish the updated
 * checked state. Radio and command templates dismiss after dispatch. The host remains responsible
 * for state mutation, action execution, dynamic-group loading and snapshot replacement.
 *
 * [header] and [footer] are composition-time slots and are never retained by Core or a catalog.
 */
@Composable
fun ActionMenuTemplate(
    snapshot: ActionTreeSnapshot,
    kind: ActionMenuTemplateKind,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    maximumDepth: Int = 5,
) {
    validateActionMenuTemplate(kind, snapshot)
    if (kind == ActionMenuTemplateKind.NESTED) validateNestedMenuMaximumDepth(maximumDepth)

    if (kind == ActionMenuTemplateKind.NESTED) {
        NestedMenu(
            snapshot = snapshot,
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            onAction = onAction,
            modifier = modifier,
            offset = offset,
            onLoadMore = onLoadMore,
            shortcutLabel = shortcutLabel,
            iconContent = iconContent,
            maximumDepth = maximumDepth,
            header = header,
            footer = footer,
        )
    } else {
        ActionDropdownMenu(
            snapshot = snapshot,
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            onAction = onAction,
            modifier = modifier,
            offset = offset,
            iconContent = iconContent,
            surface = ActionSurface.DROPDOWN_MENU,
            onLoadMore = onLoadMore,
            dismissOnAction = kind.dismissOnAction,
            shortcutLabel = shortcutLabel,
            header = header,
            footer = footer,
        )
    }
}

private fun ActionTreeSnapshot.hasOnlyPresentationKind(
    required: ActionPresentationKind,
): Boolean {
    fun matches(nodes: List<ResolvedActionTreeNode>): Boolean = nodes.all { node ->
        when (node) {
            is ResolvedActionTreeNode.Action ->
                !node.state.visible ||
                    ActionSurface.DROPDOWN_MENU !in node.definition.surfaces ||
                    node.definition.presentationKind == required
            is ResolvedActionTreeNode.Group -> matches(node.children)
            is ResolvedActionTreeNode.Submenu -> matches(node.children)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> true
        }
    }
    return matches(nodes)
}


internal fun validateActionMenuTemplate(
    kind: ActionMenuTemplateKind,
    snapshot: ActionTreeSnapshot,
) {
    kind.requiredPresentationKind?.let { required ->
        require(snapshot.hasOnlyPresentationKind(required)) {
            "Template '${kind.templateId}' requires every visible action to use '$required'"
        }
    }
}
