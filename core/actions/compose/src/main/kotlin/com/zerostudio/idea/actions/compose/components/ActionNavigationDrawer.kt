package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DismissibleDrawerSheet
import androidx.compose.material3.DismissibleNavigationDrawer
import androidx.compose.material3.DrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.PermanentDrawerSheet
import androidx.compose.material3.PermanentNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.ActionHapticEvent
import com.zerostudio.idea.actions.compose.interaction.LocalActionHapticFeedback
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Selects the Material 3 navigation drawer presentation strategy.
 *
 * MODAL is intended for compact windows, DISMISSIBLE for medium layouts, and PERMANENT for
 * expanded layouts. The host decides which mode is appropriate for its current window.
 */
enum class ActionNavigationDrawerType {
    MODAL,
    DISMISSIBLE,
    PERMANENT,
}

private sealed interface DrawerEntry {
    data class Action(
        val node: ResolvedActionTreeNode.Action,
        val ancestorsEnabled: Boolean,
    ) : DrawerEntry

    data class Header(val title: String) : DrawerEntry
    data object Separator : DrawerEntry
}

/**
 * Material 3 navigation drawer backed by an immutable, resolved ActionTreeSnapshot.
 *
 * Only visible actions targeting [ActionSurface.NAVIGATION] are rendered. Disabled ancestor groups
 * disable all descendant actions. The selected destination is represented by ActionState.checked;
 * destination changes, drawer dismissal after selection, responsive mode selection and navigation
 * itself remain host responsibilities.
 *
 * [drawerState] may be supplied by the host to retain control over open/close state. When omitted,
 * a state scoped to this composition is created. PERMANENT mode does not consume drawer state or
 * gesture configuration.
 *
 * This component never resolves Action handlers, mutates Action state, creates TaskOwners, or
 * introduces a second navigation stack.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionNavigationDrawer(
    snapshot: ActionTreeSnapshot,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    content: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    type: ActionNavigationDrawerType = ActionNavigationDrawerType.MODAL,
    drawerState: DrawerState? = null,
    gesturesEnabled: Boolean = true,
    iconContent: ActionIconContent? = null,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val effectiveDrawerState = drawerState ?: rememberDrawerState(DrawerValue.Closed)
    val entries = remember(snapshot) { collectDrawerEntries(snapshot.nodes) }

    when (type) {
        ActionNavigationDrawerType.MODAL -> {
            ModalNavigationDrawer(
                drawerContent = {
                    ModalDrawerSheet(drawerState = effectiveDrawerState) {
                        ActionNavigationDrawerContent(
                            entries = entries,
                            onAction = onAction,
                            iconContent = iconContent,
                            header = header,
                            footer = footer,
                        )
                    }
                },
                modifier = modifier,
                drawerState = effectiveDrawerState,
                gesturesEnabled = gesturesEnabled,
                content = content,
            )
        }

        ActionNavigationDrawerType.DISMISSIBLE -> {
            DismissibleNavigationDrawer(
                drawerContent = {
                    DismissibleDrawerSheet(drawerState = effectiveDrawerState) {
                        ActionNavigationDrawerContent(
                            entries = entries,
                            onAction = onAction,
                            iconContent = iconContent,
                            header = header,
                            footer = footer,
                        )
                    }
                },
                modifier = modifier,
                drawerState = effectiveDrawerState,
                gesturesEnabled = gesturesEnabled,
                content = content,
            )
        }

        ActionNavigationDrawerType.PERMANENT -> {
            PermanentNavigationDrawer(
                drawerContent = {
                    PermanentDrawerSheet {
                        ActionNavigationDrawerContent(
                            entries = entries,
                            onAction = onAction,
                            iconContent = iconContent,
                            header = header,
                            footer = footer,
                        )
                    }
                },
                modifier = modifier,
                content = content,
            )
        }
    }
}

@Composable
private fun ActionNavigationDrawerContent(
    entries: List<DrawerEntry>,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    iconContent: ActionIconContent?,
    header: (@Composable ColumnScope.() -> Unit)?,
    footer: (@Composable ColumnScope.() -> Unit)?,
) {
    val haptics = LocalActionHapticFeedback.current
    Column(
        modifier = Modifier
            .focusGroup()
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        header?.invoke(this)

        entries.forEach { entry ->
        when (entry) {
            is DrawerEntry.Action -> {
                val node = entry.node
                val definition = node.definition
                val icon = definition.icon
                val actionIconContent = iconContent
                val isEnabled = node.state.isInteractable && entry.ancestorsEnabled

                NavigationDrawerItem(
                    label = { Text(definition.title) },
                    selected = node.state.checked,
                    onClick = {
                        if (isEnabled && !node.state.checked) {
                            haptics?.perform(ActionHapticEvent.SELECTION_TICK)
                            onAction(node)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .graphicsLayer { alpha = if (isEnabled) 1f else 0.38f }
                        .semantics {
                            contentDescription = definition.accessibilityLabel ?: definition.title
                            stateDescription = buildList {
                                if (node.state.checked) add("Selected")
                                if (!isEnabled) add(node.state.disabledReason ?: "Unavailable")
                            }.joinToString(". ")
                            if (!isEnabled) disabled()
                        },
                    icon = {
                        if (icon != null && actionIconContent != null) {
                            actionIconContent.Content(
                                icon = icon,
                                modifier = Modifier.size(24.dp),
                                contentDescription = null,
                            )
                        } else {
                            Text(definition.title.take(1).uppercase())
                        }
                    },
                    badge = node.state.badge?.let { badge -> ({ Text(badge) }) },
                )
            }

            is DrawerEntry.Header -> {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 8.dp),
                )
            }

            DrawerEntry.Separator -> {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            }
        }
    }

        footer?.invoke(this)
    }
}

private fun collectDrawerEntries(
    nodes: List<ResolvedActionTreeNode>,
    ancestorsEnabled: Boolean = true,
): List<DrawerEntry> {
    val entries = ArrayList<DrawerEntry>()

    fun appendGroup(
        title: String?,
        children: List<ResolvedActionTreeNode>,
        groupEnabled: Boolean,
    ) {
        val childEntries = collectDrawerEntries(children, ancestorsEnabled && groupEnabled)
        if (childEntries.isEmpty()) return

        if (entries.isNotEmpty()) entries += DrawerEntry.Separator
        if (!title.isNullOrBlank()) entries += DrawerEntry.Header(title)
        entries += childEntries
    }

    nodes.forEach { node ->
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible && ActionSurface.NAVIGATION in node.definition.surfaces) {
                    entries += DrawerEntry.Action(node, ancestorsEnabled)
                }
            }

            is ResolvedActionTreeNode.Group -> {
                appendGroup(node.title, node.children, node.enabled)
            }

            is ResolvedActionTreeNode.Submenu -> {
                appendGroup(node.title, node.children, node.enabled)
            }

            is ResolvedActionTreeNode.Separator -> {
                if (entries.isNotEmpty()) entries += DrawerEntry.Separator
            }

            is ResolvedActionTreeNode.Header -> {
                entries += DrawerEntry.Header(node.title)
            }
        }
    }

    val normalized = ArrayList<DrawerEntry>(entries.size)
    entries.forEach { entry ->
        if (entry != DrawerEntry.Separator ||
            (normalized.isNotEmpty() && normalized.last() != DrawerEntry.Separator)
        ) {
            normalized += entry
        }
    }
    while (normalized.lastOrNull() == DrawerEntry.Separator) {
        normalized.removeAt(normalized.lastIndex)
    }
    return normalized
}
