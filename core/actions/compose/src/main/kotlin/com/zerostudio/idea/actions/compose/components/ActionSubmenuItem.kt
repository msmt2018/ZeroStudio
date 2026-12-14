package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material 3 row for a resolved submenu node.
 *
 * The component only exposes navigation intent. It never owns the active submenu path, popup
 * placement, dismissal policy or Action dispatch; those remain with the menu host.
 */
@Composable
fun ActionSubmenuItem(
    node: ResolvedActionTreeNode.Submenu,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    ancestorsEnabled: Boolean = true,
    enabledOverride: Boolean = true,
    expanded: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
    openSubmenuLabel: (String) -> String = { "Open submenu " + it },
    disabledReason: String? = null,
) {
    if (node.children.isEmpty()) return

    val enabled = ancestorsEnabled && node.enabled && enabledOverride
    val reason = disabledReason ?: when {
        !ancestorsEnabled -> "Parent action group is disabled"
        !node.enabled -> "Submenu is disabled"
        !enabledOverride -> "Submenu cannot be opened in the current navigation state"
        else -> null
    }

    DropdownMenuItem(
        modifier = modifier.semantics {
            role = Role.Button
            contentDescription = openSubmenuLabel(node.title)
            stateDescription = reason ?: if (expanded) "Expanded" else "Collapsed"
        },
        text = { Text(node.title, style = MaterialTheme.typography.bodyLarge) },
        onClick = onOpen,
        enabled = enabled,
        trailingIcon = trailingContent ?: {
            Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
}
