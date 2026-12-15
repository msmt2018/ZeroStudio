package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionCommandPalette
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Canonical command-palette template.
 *
 * Search, focus, filtering and presentation are delegated to the shared renderer. The host owns
 * visibility, localized copy, command execution, task lifecycle and restoration across surfaces.
 */
@Composable
fun CommandPaletteTemplate(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    maxResults: Int = 200,
    searchLabel: String,
    clearLabel: String,
    emptyMessage: String,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
) {
    ActionCommandPalette(
        snapshot = snapshot,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        iconContent = iconContent,
        maxResults = maxResults,
        searchLabel = searchLabel,
        clearLabel = clearLabel,
        emptyMessage = emptyMessage,
        header = header,
        footer = footer,
        shortcutLabel = shortcutLabel,
    )
}
