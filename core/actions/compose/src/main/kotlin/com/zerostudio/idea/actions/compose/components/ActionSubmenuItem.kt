package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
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
    val layoutDirection = LocalLayoutDirection.current
    val forwardKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
    val reverseKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
    val reason = disabledReason ?: when {
        !ancestorsEnabled -> "Parent action group is disabled"
        !node.enabled -> "Submenu is disabled"
        !enabledOverride -> "Submenu cannot be opened in the current navigation state"
        else -> null
    }

    DropdownMenuItem(
        modifier = modifier.height(SUBMENU_ITEM_HEIGHT)
            .semantics {
                role = Role.Button
                contentDescription = openSubmenuLabel(node.title)
                stateDescription = reason ?: if (expanded) "Expanded" else "Collapsed"
            }
            .onPreviewKeyEvent { event ->
                if (!enabled || event.type != KeyEventType.KeyDown) {
                    false
                } else when (event.key) {
                    forwardKey -> {
                        if (!expanded) {
                            onOpen()
                            true
                        } else {
                            false
                        }
                    }
                    reverseKey -> {
                        if (expanded) {
                            onOpen()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            },
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
        text = {
            Text(
                node.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = MaterialTheme.typography.bodyLarge.fontSize * SUBMENU_CONTENT_SCALE,
                    lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * SUBMENU_CONTENT_SCALE,
                ),
            )
        },
        onClick = onOpen,
        enabled = enabled,
        trailingIcon = trailingContent ?: {
            Text(
                "›",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize * SUBMENU_CONTENT_SCALE,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

private const val SUBMENU_CONTENT_SCALE = 0.8f
private val SUBMENU_ITEM_HEIGHT = 38.dp
