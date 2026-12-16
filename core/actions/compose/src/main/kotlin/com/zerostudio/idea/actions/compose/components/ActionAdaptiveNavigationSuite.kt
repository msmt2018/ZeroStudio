package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.ExperimentalMaterial3AdaptiveNavigationSuiteApi
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteItem
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics
import com.zerostudio.idea.actions.compose.tree.ActionTreeProjectionEntry
import com.zerostudio.idea.actions.compose.tree.rememberFlattenedActionTree
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Adaptive Material 3 navigation host backed by the shared immutable Action tree projection.
 *
 * Material's NavigationSuiteScaffold selects NavigationBar/Rail/Drawer presentation from the
 * current window adaptive information. The selected destination remains host-published in the
 * ActionTreeSnapshot; this renderer does not keep a parallel navigation selection or back stack.
 */
@OptIn(ExperimentalMaterial3AdaptiveNavigationSuiteApi::class)
@Composable
fun ActionAdaptiveNavigationSuite(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    primaryActionContent: (@Composable () -> Unit)? = null,
    navigationContentDescription: String? = null,
) {
    val entries = rememberFlattenedActionTree(snapshot, ActionSurface.NAVIGATION)
        .filterIsInstance<ActionTreeProjectionEntry.Action>()
    val selectedCount = entries.count { it.node.state.checked }
    require(entries.isEmpty() || selectedCount == 1) {
        "Adaptive navigation requires exactly one checked destination when destinations exist"
    }

    NavigationSuiteScaffold(
        modifier = modifier.then(
            if (navigationContentDescription == null) Modifier
            else Modifier.semantics { contentDescription = navigationContentDescription },
        ),
        navigationItems = {
            entries.forEach { entry ->
                val node = entry.node
                val definition = node.definition
                val state = if (entry.ancestorsEnabled) node.state else node.state.copy(
                    enabled = false,
                    disabledReason = node.state.disabledReason ?: "Parent navigation group is disabled",
                )
                rememberActionSelectionHaptics(
                    identity = definition.id,
                    selected = state.checked,
                    toggle = false,
                )
                NavigationSuiteItem(
                    selected = state.checked,
                    onClick = {
                        if (state.isInteractable && !state.checked) onAction(node)
                    },
                    enabled = state.isInteractable,
                    icon = {
                        val icon = definition.icon
                        if (icon != null && iconContent != null) {
                            iconContent.Content(
                                icon = icon,
                                modifier = Modifier.size(24.dp),
                                contentDescription = null,
                            )
                        } else {
                            Text(definition.title.take(1).uppercase())
                        }
                    },
                    label = { Text(definition.title) },
                    badge = node.state.badge?.takeIf(String::isNotBlank)?.let { badge ->
                        { Text(badge) }
                    },
                )
            }
        },
        primaryActionContent = { primaryActionContent?.invoke() },
        content = content,
    )
}
