package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zerostudio.idea.actions.compose.components.ActionMenuItem
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuActionEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuCheckboxEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuCustomEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuRadioEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSeparatorEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuStatusEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSubmenuEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuSwitchEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuTextEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuTextFieldEntry

/**
 * Desktop-style recursive cascading menu.
 *
 * Every submenu is a separate Popup positioned relative to its triggering row. The position
 * provider flips horizontally when there is insufficient room and clamps vertically to the
 * available window. The entry model is immutable; callbacks remain host-owned.
 */
@Composable
fun ActionCascadingMenu(
    entries: List<ActionMenuEntry>,
    expanded: Boolean,
    anchorBounds: IntRect,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    minimumWidth: androidx.compose.ui.unit.Dp = 220.dp,
    maximumWidth: androidx.compose.ui.unit.Dp = 360.dp,
    contentPadding: androidx.compose.ui.unit.Dp = 4.dp,
) {
    if (!expanded) return
    ActionCascadingPopup(
        anchorBoundsOverride = anchorBounds,
        placement = CascadingPopupPlacement.Below,
        onDismissRequest = onDismissRequest,
        modifier = modifier,
    ) {
        CascadingMenuLevel(
            entries = entries,
            onDismissRequest = onDismissRequest,
            minimumWidth = minimumWidth,
            maximumWidth = maximumWidth,
            contentPadding = contentPadding,
        )
    }
}

@Composable
internal fun ActionCascadingPopup(
    anchorBoundsOverride: IntRect? = null,
    placement: CascadingPopupPlacement = CascadingPopupPlacement.Side,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val direction = LocalLayoutDirection.current
    Popup(
        popupPositionProvider = CascadingPopupPositionProvider(direction, anchorBoundsOverride, placement),
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 3.dp,
            shadowElevation = 8.dp,
        ) {
            content()
        }
    }
}

@Composable
private fun CascadingMenuLevel(
    entries: List<ActionMenuEntry>,
    onDismissRequest: () -> Unit,
    minimumWidth: androidx.compose.ui.unit.Dp,
    maximumWidth: androidx.compose.ui.unit.Dp,
    contentPadding: androidx.compose.ui.unit.Dp,
) {
    Column(
        modifier = Modifier
            .widthIn(min = minimumWidth, max = maximumWidth)
            .padding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        entries.filter(ActionMenuEntry::visible).forEach { entry ->
            when (entry) {
                is ActionMenuActionEntry -> ActionMenuItem(
                    node = entry.node,
                    onClick = {
                        if (entry.enabled && entry.node.state.isInteractable) {
                            entry.onInvoke(entry.node)
                            onDismissRequest()
                        }
                    },
                    ancestorsEnabled = entry.enabled,
                )
                is ActionMenuCheckboxEntry -> DropdownMenuItem(
                    text = { Text(entry.label) },
                    onClick = { if (entry.enabled) entry.onCheckedChange(!entry.checked) },
                    enabled = entry.enabled,
                    trailingIcon = {
                        Checkbox(
                            checked = entry.checked,
                            onCheckedChange = null,
                            enabled = entry.enabled,
                        )
                    },
                )
                is ActionMenuRadioEntry -> DropdownMenuItem(
                    text = { Text(entry.label) },
                    onClick = { if (entry.enabled) entry.onSelect() },
                    enabled = entry.enabled,
                    trailingIcon = {
                        RadioButton(
                            selected = entry.selected,
                            onClick = null,
                            enabled = entry.enabled,
                        )
                    },
                )
                is ActionMenuSwitchEntry -> DropdownMenuItem(
                    text = { Text(entry.label) },
                    onClick = { if (entry.enabled) entry.onCheckedChange(!entry.checked) },
                    enabled = entry.enabled,
                    trailingIcon = {
                        Switch(
                            checked = entry.checked,
                            onCheckedChange = null,
                            enabled = entry.enabled,
                        )
                    },
                )
                is ActionMenuTextEntry -> Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                    entry.supportingText?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                is ActionMenuTextFieldEntry -> TextField(
                    value = entry.value,
                    onValueChange = entry.onValueChange,
                    enabled = entry.enabled,
                    label = { Text(entry.label) },
                    placeholder = { entry.placeholder?.let { Text(it) } },
                    singleLine = entry.singleLine,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                is ActionMenuStatusEntry -> Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text(entry.text, style = MaterialTheme.typography.bodyMedium)
                    entry.supportingText?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (entry.busy) CircularProgressIndicator(
                        modifier = Modifier.padding(top = 6.dp),
                        strokeWidth = 2.dp,
                    )
                }
                is ActionMenuSeparatorEntry -> HorizontalDivider()
                is ActionMenuCustomEntry -> entry.content.invoke(this, Modifier)
                is ActionMenuSubmenuEntry -> ActionCascadingMenuItem(
                    entry = entry,
                    onDismissRequest = onDismissRequest,
                ) {
                    CascadingMenuLevel(
                        entries = entry.children,
                        onDismissRequest = onDismissRequest,
                        minimumWidth = minimumWidth,
                        maximumWidth = maximumWidth,
                        contentPadding = contentPadding,
                    )
                }
            }
        }
    }
}

/** Places child menus on the logical forward side and flips them when the window edge is reached. */
internal enum class CascadingPopupPlacement { Below, Side }

private class CascadingPopupPositionProvider(
    private val preferredDirection: LayoutDirection,
    private val anchorOverride: IntRect?,
    private val placement: CascadingPopupPlacement,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): androidx.compose.ui.unit.IntOffset {
        val anchor = anchorOverride ?: anchorBounds
        val gap = 2
        if (placement == CascadingPopupPlacement.Below) {
            val x = anchor.left.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
            val below = anchor.bottom + gap
            val above = anchor.top - popupContentSize.height - gap
            val y = if (below + popupContentSize.height <= windowSize.height) below
            else above.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
            return androidx.compose.ui.unit.IntOffset(x, y)
        }
        val forwardX = if (preferredDirection == LayoutDirection.Ltr) {
            anchor.right + gap
        } else {
            anchor.left - popupContentSize.width - gap
        }
        val backwardX = if (preferredDirection == LayoutDirection.Ltr) {
            anchor.left - popupContentSize.width - gap
        } else {
            anchor.right + gap
        }
        val x = when {
            forwardX >= 0 && forwardX + popupContentSize.width <= windowSize.width -> forwardX
            backwardX >= 0 && backwardX + popupContentSize.width <= windowSize.width -> backwardX
            else -> forwardX.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        }
        val y = anchor.top.coerceIn(
            0,
            (windowSize.height - popupContentSize.height).coerceAtLeast(0),
        )
        return androidx.compose.ui.unit.IntOffset(x, y)
    }
}
