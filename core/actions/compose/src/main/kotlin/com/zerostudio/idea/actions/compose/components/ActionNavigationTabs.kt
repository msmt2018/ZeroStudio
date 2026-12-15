package com.zerostudio.idea.actions.compose.components
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Layout policy for the visible portion of a navigation tab surface. */
enum class ActionNavigationTabsLayout {
    FIXED,
    SCROLLABLE,
}

private data class NavigationTabEntry(
    val node: ResolvedActionTreeNode.Action,
    val ancestorsEnabled: Boolean,
)

/**
 * Material 3 primary navigation tabs backed by a resolved immutable Action tree.
 *
 * Exactly one visible destination must be checked whenever the navigation tree is non-empty.
 * The checked state is authoritative and is never copied into local Compose state. A bounded
 * overflow projection can move non-selected destinations into a dropdown; the selected destination
 * is always retained in the tab row. All destination changes are emitted to the host.
 *
 * The host owns destination registration, back-stack policy, state restoration, navigation and
 * Action dispatch. This renderer owns only the transient overflow-menu expansion state.
 */
@Composable
fun ActionNavigationTabs(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    layout: ActionNavigationTabsLayout = ActionNavigationTabsLayout.SCROLLABLE,
    maximumVisibleTabs: Int? = null,
    overflowLabel: String = "More",
    overflowContentDescription: String = "More navigation destinations",
) {
    require(maximumVisibleTabs == null || maximumVisibleTabs in 1..50) {
        "maximumVisibleTabs must be null or between 1 and 50"
    }
    require(overflowLabel.isNotBlank()) { "overflowLabel cannot be blank" }
    require(overflowContentDescription.isNotBlank()) {
        "overflowContentDescription cannot be blank"
    }

    val entries = remember(snapshot.nodes) { collectNavigationTabs(snapshot.nodes) }
    val selectedIndices = entries.indices.filter { entries[it].node.state.checked }
    require(entries.isEmpty() || selectedIndices.size == 1) {
        "Navigation tabs require exactly one checked destination when destinations exist"
    }

    val selectedIndex = selectedIndices.singleOrNull()
    val visibleIndices = remember(entries, maximumVisibleTabs, selectedIndex) {
        val limit = maximumVisibleTabs?.coerceAtMost(entries.size) ?: entries.size
        if (limit == entries.size || selectedIndex == null || selectedIndex < limit) {
            (0 until limit).toList()
        } else {
            ((0 until (limit - 1)).toList() + selectedIndex).sorted()
        }
    }
    val visibleIndexSet = remember(visibleIndices) { visibleIndices.toSet() }
    val overflowEntries = remember(entries, visibleIndexSet) {
        entries.filterIndexed { index, _ -> index !in visibleIndexSet }
    }
    val visibleEntries = remember(entries, visibleIndices) {
        visibleIndices.map(entries::get)
    }
    val selectedVisibleIndex = selectedIndex?.let(visibleIndices::indexOf)?.takeIf { it >= 0 } ?: 0

    var overflowExpanded by remember(
        snapshot.treeId,
        snapshot.contextId,
        snapshot.contextRevision,
        snapshot.registryVersion,
    ) {
        mutableStateOf(false)
    }

    Row(
        modifier = modifier.focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (visibleEntries.isNotEmpty()) {
            Box(modifier = Modifier.weight(1f)) {
                when (layout) {
                    ActionNavigationTabsLayout.FIXED -> PrimaryTabRow(
                        selectedTabIndex = selectedVisibleIndex,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        visibleEntries.forEach { entry ->
                            NavigationTab(entry, iconContent, onAction)
                        }
                    }

                    ActionNavigationTabsLayout.SCROLLABLE -> PrimaryScrollableTabRow(
                        selectedTabIndex = selectedVisibleIndex,
                        modifier = Modifier.fillMaxWidth(),
                        edgePadding = 0.dp,
                    ) {
                        visibleEntries.forEach { entry ->
                            NavigationTab(entry, iconContent, onAction)
                        }
                    }
                }
            }
        }

        if (overflowEntries.isNotEmpty()) {
            Box {
                TextButton(
                    onClick = { overflowExpanded = true },
                    modifier = Modifier.semantics { contentDescription = overflowContentDescription },
                ) {
                    Text(overflowLabel)
                }
                DropdownMenu(
                    expanded = overflowExpanded,
                    onDismissRequest = { overflowExpanded = false },
                ) {
                    overflowEntries.forEach { entry ->
                        val node = entry.node
                        val badgeText = node.state.badge
                        DropdownMenuItem(
                            text = { Text(node.definition.title) },
                            onClick = {
                                overflowExpanded = false
                                if (node.state.isInteractable && entry.ancestorsEnabled && !node.state.checked) {
                                    onAction(node)
                                }
                            },
                            enabled = node.state.isInteractable && entry.ancestorsEnabled,
                            trailingIcon = if (badgeText.isNullOrBlank()) {
                                null
                            } else {
                                { Badge { Text(badgeText) } }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationTab(
    entry: NavigationTabEntry,
    iconContent: ActionIconContent?,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
) {
    val node = entry.node
    val definition = node.definition
    rememberActionSelectionHaptics(identity = definition.id, selected = node.state.checked, toggle = false)
    val enabled = node.state.isInteractable && entry.ancestorsEnabled
    val icon = definition.icon
    val badgeText = node.state.badge
    Tab(
        selected = node.state.checked,
        onClick = { if (enabled && !node.state.checked) onAction(node) },
        enabled = enabled,
        text = { Text(definition.title) },
        icon = if (icon != null || !badgeText.isNullOrBlank()) {
            {
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (icon != null && iconContent != null) {
                        iconContent.Content(
                            icon = icon,
                            modifier = Modifier.size(24.dp),
                            contentDescription = null,
                        )
                    } else {
                        Text(definition.title.take(1).uppercase())
                    }
                    if (!badgeText.isNullOrBlank()) {
                        Badge(modifier = Modifier.align(Alignment.TopEnd)) {
                            Text(badgeText)
                        }
                    }
                }
            }
        } else {
            null
        },
    )
}

private fun collectNavigationTabs(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): List<NavigationTabEntry> = buildList {
    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible && ActionSurface.NAVIGATION in node.definition.surfaces) {
                    add(NavigationTabEntry(node, ancestorsEnabled))
                }
            }

            is ResolvedActionTreeNode.Group ->
                addAll(collectNavigationTabs(node.children, ancestorsEnabled && node.enabled))

            is ResolvedActionTreeNode.Submenu ->
                addAll(collectNavigationTabs(node.children, ancestorsEnabled && node.enabled))

            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
}
