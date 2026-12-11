package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Single-choice dropdown menu with explicit, independently selected radio groups.
 *
 * Every visible action on the dropdown surface must declare RADIO_MENU_ITEM and a non-null
 * ActionGroupId. Each group must contain exactly one checked action. The host owns the selection
 * model: [onAction] is the only mutation/dispatch boundary and the next snapshot must carry the
 * committed checked state. This renderer never changes ActionState.
 *
 * Different ActionGroupIds are independent selection domains, including when their actions are
 * nested under different visual tree nodes. A disabled action may remain selected.
 */
@Composable
fun RadioMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    validateRadioMenu(snapshot)

    ActionMenuTemplate(
        snapshot = snapshot,
        kind = ActionMenuTemplateKind.RADIO,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        onLoadMore = onLoadMore,
        header = header,
        footer = footer,
    )
}

/**
 * Validates the radio selection invariant against the same surface projection that is rendered.
 *
 * Validation is performed before composition so malformed host snapshots fail deterministically
 * rather than displaying multiple checked values or an ambiguous group.
 */
internal fun validateRadioMenu(snapshot: ActionTreeSnapshot) {
    val checkedByGroup = LinkedHashMap<ActionGroupId, Int>()

    fun visit(nodes: List<ResolvedActionTreeNode>) {
        nodes.forEach { node ->
            when (node) {
                is ResolvedActionTreeNode.Action -> {
                    if (!node.state.visible || ActionSurface.DROPDOWN_MENU !in node.definition.surfaces) {
                        return@forEach
                    }
                    require(node.definition.presentationKind == ActionPresentationKind.RADIO_MENU_ITEM) {
                        "RadioMenu requires every visible dropdown action to use RADIO_MENU_ITEM"
                    }
                    val groupId = requireNotNull(node.definition.groupId) {
                        "RadioMenu action '${node.definition.id}' must declare an ActionGroupId"
                    }
                    if (node.state.checked) {
                        checkedByGroup[groupId] = (checkedByGroup[groupId] ?: 0) + 1
                        require(checkedByGroup.getValue(groupId) == 1) {
                            "Radio group '$groupId' contains more than one checked action"
                        }
                    } else {
                        checkedByGroup.putIfAbsent(groupId, 0)
                    }
                }
                is ResolvedActionTreeNode.Group -> visit(node.children)
                is ResolvedActionTreeNode.Submenu -> visit(node.children)
                is ResolvedActionTreeNode.Separator,
                is ResolvedActionTreeNode.Header -> Unit
            }
        }
    }

    visit(snapshot.nodes)
    require(checkedByGroup.isNotEmpty()) { "RadioMenu requires at least one visible radio action" }
    val unselectedGroups = checkedByGroup.filterValues { it == 0 }.keys
    require(unselectedGroups.isEmpty()) {
        "Every radio group must have exactly one checked action; missing selection for: ${unselectedGroups.joinToString()}"
    }
}
