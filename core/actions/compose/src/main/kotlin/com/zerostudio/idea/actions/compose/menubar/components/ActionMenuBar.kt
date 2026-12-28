package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistry

@Composable
fun ActionMenuBar(
    registry: ActionMenuBarRegistry,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    menuSpacing: Dp = 2.dp,
    itemHorizontalPadding: Dp = 10.dp,
    itemVerticalPadding: Dp = 6.dp,
    minimumItemHeight: Dp = 32.dp,
    leadingContent: (@Composable RowScope.() -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val menus = registry.menus.value
    var activeMenuId by remember(registry) { mutableStateOf<ActionMenuBarMenuId?>(null) }
    val activeMenu = remember(menus, activeMenuId) { menus.firstOrNull { it.id == activeMenuId } }

    LaunchedEffect(menus, activeMenuId) {
        if (activeMenuId != null && activeMenu == null) activeMenuId = null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = minimumItemHeight)
                .padding(horizontal = 4.dp)
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(menuSpacing),
        ) {
            leadingContent?.invoke(this)
            menus.forEach { menu ->
                MenuBarItem(
                    menu = menu,
                    activeMenuId = activeMenuId,
                    enabled = enabled,
                    itemHorizontalPadding = itemHorizontalPadding,
                    itemVerticalPadding = itemVerticalPadding,
                    minimumItemHeight = minimumItemHeight,
                    onToggle = {
                        if (enabled && menu.enabled) {
                            activeMenuId = if (activeMenuId == menu.id) null else menu.id
                            menu.onClick?.invoke()
                        }
                    },
                    onClose = { if (activeMenuId == menu.id) activeMenuId = null },
                    onHover = {
                        if (enabled && menu.enabled && activeMenuId != null) {
                            activeMenuId = menu.id
                            menu.onHover?.invoke()
                        }
                    },
                )
            }
            trailingContent?.invoke(this)
        }
    }
}

@Composable
private fun RowScope.MenuBarItem(
    menu: ActionMenuBarMenuDefinition,
    activeMenuId: ActionMenuBarMenuId?,
    enabled: Boolean,
    itemHorizontalPadding: Dp,
    itemVerticalPadding: Dp,
    minimumItemHeight: Dp,
    onToggle: () -> Unit,
    onClose: () -> Unit,
    onHover: () -> Unit,
) {
    val expanded = activeMenuId == menu.id
    val effectiveEnabled = enabled && menu.enabled
    val pointerHandler by rememberUpdatedState(menu.onPointerEvent)
    val hoverHandler by rememberUpdatedState(onHover)
    val interactionSource = remember(menu.id) { MutableInteractionSource() }

    Box {
        Surface(
            modifier = Modifier
                .heightIn(min = minimumItemHeight)
                .focusable()
                .semantics {
                    role = Role.Button
                    contentDescription = menu.accessibilityLabel
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                    if (expanded) {
                        collapse(label = "Collapse", action = { onClose(); true })
                    } else {
                        expand(label = "Expand", action = { onToggle(); true })
                    }
                }
                .onPreviewKeyEvent { event ->
                    if (!effectiveEnabled || event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.Enter, Key.Spacebar, Key.DirectionDown -> {
                            onToggle()
                            true
                        }
                        Key.Escape -> {
                            if (expanded) { onClose(); true } else false
                        }
                        else -> false
                    }
                }
                .pointerInput(menu.id, activeMenuId, effectiveEnabled) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            pointerHandler?.invoke(event)
                            if (event.type == PointerEventType.Move && effectiveEnabled) {
                                hoverHandler()
                            }
                        }
                    }
                }
                .combinedClickable(
                    enabled = effectiveEnabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onToggle,
                    onLongClick = menu.onLongClick,
                    onDoubleClick = menu.onDoubleClick,
                ),
            color = if (expanded) MaterialTheme.colorScheme.surfaceContainerHighest
            else MaterialTheme.colorScheme.surfaceContainer,
            contentColor = if (expanded) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(6.dp),
        ) {
            Box(
                modifier = Modifier.padding(
                    horizontal = itemHorizontalPadding,
                    vertical = itemVerticalPadding,
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = menu.label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        DropdownMenu(expanded = expanded, onDismissRequest = onClose) {
            menu.content.invoke(this)
        }
    }
}
