package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuEntry

/**
 * One cascading submenu row. Its child popup is anchored to the row's window bounds,
 * allowing the popup position provider to flip at the window edge.
 */
@Composable
fun ActionCascadingMenuItem(
    entry: ActionMenuEntry,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    require(entry is com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSubmenuEntry)
    var expanded by remember(entry.id) { mutableStateOf(false) }
    var anchorBounds by remember(entry.id) { mutableStateOf<IntRect?>(null) }
    val layoutDirection = LocalLayoutDirection.current
    val openKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
    val closeKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight

    Box(modifier = modifier.fillMaxWidth()) {
        DropdownMenuItem(
            modifier = Modifier
                .onGloballyPositioned { anchorBounds = it.boundsInWindow().let { rect ->
                    IntRect(
                        left = rect.left.toInt(),
                        top = rect.top.toInt(),
                        right = rect.right.toInt(),
                        bottom = rect.bottom.toInt(),
                    )
                } }
                .onPreviewKeyEvent { event ->
                    if (!entry.enabled || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        openKey -> {
                            expanded = true
                            true
                        }
                        closeKey -> {
                            if (expanded) {
                                expanded = false
                                true
                            } else false
                        }
                        Key.Escape -> {
                            if (expanded) {
                                expanded = false
                                true
                            } else false
                        }
                        else -> false
                    }
                }
                .focusProperties { canFocus = entry.enabled },
            text = {
                Text(
                    text = (entry as com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSubmenuEntry).label,
                    color = if (entry.enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
                )
            },
            onClick = { expanded = !expanded },
            enabled = entry.enabled,
            trailingIcon = {
                Text(
                    text = if (layoutDirection == LayoutDirection.Ltr) "›" else "‹",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
        )
        val bounds = anchorBounds
        if (expanded && bounds != null) {
            ActionCascadingPopup(
                anchorBoundsOverride = null,
                placement = CascadingPopupPlacement.Side,
                onDismissRequest = {
                    expanded = false
                    onDismissRequest()
                },
                content = content,
            )
        }
    }
}
