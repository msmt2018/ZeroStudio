package com.zerostudio.idea.actions.compose.menubar.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.VerticalDivider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionCheckboxMenuItem
import com.zerostudio.idea.actions.compose.components.ActionMenuItem
import com.zerostudio.idea.actions.compose.components.ActionRadioMenuItem
import com.zerostudio.idea.actions.compose.components.ActionSubmenuItem
import com.zerostudio.idea.actions.compose.components.ActionSwitchMenuItem
import com.zerostudio.idea.actions.compose.menubar.interaction.CascadingMenuState
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarAuxiliaryEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarStyle
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Desktop-style menu bar backed by resolved Actions Core snapshots.
 *
 * Root and child popups are independent Popup windows. Every submenu remains rendered alongside
 * its parent while open; nested navigation is not implemented as a drill-down replacement screen.
 */
@Composable
fun ActionMenuBar(
    menus: List<ActionMenuBarMenuDefinition>,
    snapshots: Map<ActionMenuBarMenuDefinition, ActionTreeSnapshot>,
    onAction: (ActionMenuBarMenuDefinition, ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionMenuBarMenuDefinition, ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
    footer: (@Composable ColumnScope.(ActionMenuBarMenuDefinition) -> Unit)? = null,
    auxiliaryEntries: Map<ActionMenuBarMenuId, List<ActionMenuBarAuxiliaryEntry>> = emptyMap(),
    style: ActionMenuBarStyle = ActionMenuBarStyle.Desktop,
) {
    var state by remember { mutableStateOf(CascadingMenuState()) }
    val windowSize = LocalWindowInfo.current.containerSize
    val density = LocalDensity.current
    val windowWidth = with(density) { windowSize.width.toDp() }.coerceAtLeast(1.dp)
    val windowHeight = with(density) { windowSize.height.toDp() }.coerceAtLeast(1.dp)
    val orderedMenus = remember(menus) { menus.sortedBy(ActionMenuBarMenuDefinition::order) }

    BackHandler(enabled = state.isOpen) {
        state = state.closeDeepestOrMenu()
    }

    Row(modifier = modifier.focusGroup().height(IntrinsicSize.Min)) {
        orderedMenus.forEachIndexed { menuIndex, menu ->
            if (menuIndex > 0) {
                Spacer(Modifier.width(style.menuSpacing))
            }
            if (menuIndex > 0 && style.menuBarDividerEnabled) {
                Spacer(Modifier.width(style.menuBarDividerHorizontalSpacing))
                VerticalDivider(
                    modifier = Modifier.padding(vertical = style.menuBarDividerVerticalInset),
                    thickness = style.menuBarDividerThickness,
                    color = style.menuBarDividerColor ?: MaterialTheme.colorScheme.outlineVariant,
                )
                Spacer(Modifier.width(style.menuBarDividerHorizontalSpacing))
            }
            val menuStyle = menu.resolveStyle(style).resolveForWindow(windowWidth, windowHeight)
            val interaction = remember(menu.id) { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            LaunchedEffect(hovered, state.activeMenuId, menu.id) {
                if (hovered && state.isOpen && state.activeMenuId != menu.id) {
                    state = state.openMenu(menu.id)
                }
            }

            Box {
                val triggerFocusRequester = remember(menu.id) { FocusRequester() }
                var wasMenuOpen by remember(menu.id) { mutableStateOf(false) }
                LaunchedEffect(state.activeMenuId) {
                    if (wasMenuOpen && state.activeMenuId == null) {
                        triggerFocusRequester.requestFocus()
                    }
                    wasMenuOpen = state.activeMenuId == menu.id
                }
                val popupFocusRequester = remember(menu.id) { FocusRequester() }
                Text(
                    text = menu.title,
                    modifier = Modifier
                        .focusRequester(triggerFocusRequester)
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (event.key) {
                                Key.DirectionDown, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                    state = state.openMenu(menu.id)
                                    true
                                }
                                Key.DirectionRight -> {
                                    val index = orderedMenus.indexOfFirst { it.id == menu.id }
                                    val next = orderedMenus.getOrNull(index + 1)
                                    if (next != null) {
                                        state = state.openMenu(next.id)
                                        true
                                    } else false
                                }
                                Key.DirectionLeft -> {
                                    val index = orderedMenus.indexOfFirst { it.id == menu.id }
                                    val previous = orderedMenus.getOrNull(index - 1)
                                    if (previous != null) {
                                        state = state.openMenu(previous.id)
                                        true
                                    } else false
                                }
                                else -> false
                            }
                        }
                        .hoverable(interaction)
                        .combinedClickable(
                            interactionSource = interaction,
                            indication = null,
                            onClick = { state = state.toggleMenu(menu.id) },
                            onLongClick = { state = state.openMenu(menu.id) },
                        )
                        .semantics {
                            contentDescription = menu.accessibilityLabel ?: menu.title
                            role = Role.Button
                            stateDescription = if (state.activeMenuId == menu.id) {
                                "Expanded"
                            } else {
                                "Collapsed"
                            }
                        }
                        .heightIn(min = menuStyle.triggerMinHeight)
                        .background(
                            color = if (state.activeMenuId == menu.id) {
                                menuStyle.triggerSelectedContainer ?: MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                menuStyle.triggerContainer ?: androidx.compose.ui.graphics.Color.Transparent
                            },
                            shape = RoundedCornerShape(menuStyle.triggerCornerRadius),
                        )
                        .padding(horizontal = menuStyle.triggerHorizontalPadding, vertical = menuStyle.triggerVerticalPadding),
                    style = menuStyle.triggerTextStyle ?: style.triggerTextStyle ?: MaterialTheme.typography.labelLarge,
                    color = if (state.activeMenuId == menu.id) {
                        menuStyle.triggerSelectedContent ?: style.triggerSelectedContent ?: MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        menuStyle.triggerContent ?: style.triggerContent ?: MaterialTheme.colorScheme.onSurface
                    },
                )

                if (state.activeMenuId == menu.id) {
                    val snapshot = snapshots[menu]
                    if (snapshot != null) {
                        Popup(
                            popupPositionProvider = RootMenuPopupPositionProvider,
                            onDismissRequest = { state = state.closed() },
                            properties = PopupProperties(focusable = true),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(menuStyle.popupCornerRadius),
                                color = menuStyle.popupContainerColor ?: MaterialTheme.colorScheme.surfaceContainer,
                                contentColor = menuStyle.popupContentColor ?: MaterialTheme.colorScheme.onSurface,
                                tonalElevation = menuStyle.popupElevation,
                                shadowElevation = menuStyle.popupElevation,
                            ) {
                                val focusManager = LocalFocusManager.current
                                val popupMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.72f
                                LaunchedEffect(menu.id) {
                                    popupFocusRequester.requestFocus()
                                    focusManager.moveFocus(FocusDirection.Down)
                                }
                                Column(
                                    modifier = Modifier
                                        .focusRequester(popupFocusRequester)
                                        .focusable()
                                        .focusGroup()
                                        .widthIn(min = MenuBarPopupMinWidth, max = MenuBarPopupMaxWidth)
                                        .width(IntrinsicSize.Max)
                                        .heightIn(max = popupMaxHeight)
                                        .verticalScroll(rememberScrollState())
                                        .onKeyEvent { event ->
                                            if (event.type != KeyEventType.KeyDown) {
                                                false
                                            } else {
                                                when (event.key) {
                                                    Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                                                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                                                    Key.Escape -> {
                                                        state = state.closeDeepestOrMenu()
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            }
                                        }
                                        .then(if (menuStyle.popupWidth != null) Modifier.width(menuStyle.popupWidth) else Modifier.widthIn(min = menuStyle.popupMinWidth, max = menuStyle.popupMaxWidth))
                                        .heightIn(max = menuStyle.popupMaxHeight)
                                        .verticalScroll(rememberScrollState())
                                        .padding(horizontal = menuStyle.popupHorizontalPadding, vertical = menuStyle.popupVerticalPadding),
                                ) {
                                    CompositionLocalProvider(LocalTextStyle provides (menuStyle.itemTextStyle ?: style.itemTextStyle ?: MaterialTheme.typography.bodyMedium)) {
                                    header?.invoke(this, menu)
                                    CascadingMenuNodes(
                                        nodes = snapshot.nodes,
                                        path = emptyList(),
                                        auxiliaryEntries = auxiliaryEntries[menu.id].orEmpty(),
                                        state = state,
                                        onStateChange = { state = it },
                                        onAction = { action ->
                                            onAction(menu, action)
                                            if (action.definition.presentationKind !=
                                                ActionPresentationKind.CHECKBOX_MENU_ITEM &&
                                                action.definition.presentationKind !=
                                                ActionPresentationKind.SWITCH_MENU_ITEM
                                            ) {
                                                state = state.closed()
                                            }
                                        },
                                        iconContent = iconContent,
                                        shortcutLabel = shortcutLabel,
                                        onLoadMore = { nodeId, continuation ->
                                            onLoadMore?.invoke(menu, nodeId, continuation)
                                        },
                                        style = menuStyle,
                                    )
                                    footer?.invoke(this, menu)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CascadingMenuNodes(
    nodes: List<ResolvedActionTreeNode>,
    path: List<ActionNodeId>,
    auxiliaryEntries: List<ActionMenuBarAuxiliaryEntry>,
    state: CascadingMenuState,
    onStateChange: (CascadingMenuState) -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    iconContent: ActionIconContent?,
    shortcutLabel: ((ActionDefinition) -> String?)?,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)?,
    ancestorsEnabled: Boolean = true,
    style: ActionMenuBarStyle,
) {
    val layoutDirection = LocalLayoutDirection.current
    val forwardKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
    val reverseKey = if (layoutDirection == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
    val currentState by rememberUpdatedState(state)
    val localEntries = auxiliaryEntries
        .filter { it.parentPath == path }
        .sortedBy(ActionMenuBarAuxiliaryEntry::order)
    var auxiliaryIndex = 0

    nodes.forEach { node ->
        while (auxiliaryIndex < localEntries.size &&
            localEntries[auxiliaryIndex].order <= node.order
        ) {
            RenderAuxiliaryMenuEntry(localEntries[auxiliaryIndex], style)
            auxiliaryIndex += 1
        }
        when (node) {
            is ResolvedActionTreeNode.Action -> {
                if (node.state.visible) {
                    val dispatch = { onAction(node) }
                    when (node.definition.presentationKind) {
                        ActionPresentationKind.CHECKBOX_MENU_ITEM -> ActionCheckboxMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = Modifier.heightIn(min = style.itemMinHeight),
                            contentPadding = PaddingValues(horizontal = style.itemHorizontalPadding, vertical = style.itemVerticalPadding),
                            textStyle = style.itemTextStyle,
                            supportingTextStyle = style.secondaryTextStyle,
                            shortcutTextStyle = style.secondaryTextStyle,
                            iconSizeOverride = style.iconSize,
                            iconTextSpacing = style.iconTextSpacing,
                            contentColorOverride = style.itemContentColor,
                            secondaryContentColorOverride = style.secondaryContentColor,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = ActionSurface.DROPDOWN_MENU,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        ActionPresentationKind.RADIO_MENU_ITEM -> ActionRadioMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = Modifier.heightIn(min = style.itemMinHeight),
                            contentPadding = PaddingValues(horizontal = style.itemHorizontalPadding, vertical = style.itemVerticalPadding),
                            textStyle = style.itemTextStyle,
                            supportingTextStyle = style.secondaryTextStyle,
                            shortcutTextStyle = style.secondaryTextStyle,
                            iconSizeOverride = style.iconSize,
                            iconTextSpacing = style.iconTextSpacing,
                            contentColorOverride = style.itemContentColor,
                            secondaryContentColorOverride = style.secondaryContentColor,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = ActionSurface.DROPDOWN_MENU,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        ActionPresentationKind.SWITCH_MENU_ITEM -> ActionSwitchMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = Modifier.heightIn(min = style.itemMinHeight),
                            contentPadding = PaddingValues(horizontal = style.itemHorizontalPadding, vertical = style.itemVerticalPadding),
                            textStyle = style.itemTextStyle,
                            supportingTextStyle = style.secondaryTextStyle,
                            shortcutTextStyle = style.secondaryTextStyle,
                            iconSizeOverride = style.iconSize,
                            iconTextSpacing = style.iconTextSpacing,
                            contentColorOverride = style.itemContentColor,
                            secondaryContentColorOverride = style.secondaryContentColor,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = ActionSurface.DROPDOWN_MENU,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                        else -> ActionMenuItem(
                            node = node,
                            onClick = dispatch,
                            modifier = Modifier.heightIn(min = style.itemMinHeight),
                            contentPadding = PaddingValues(horizontal = style.itemHorizontalPadding, vertical = style.itemVerticalPadding),
                            textStyle = style.itemTextStyle,
                            supportingTextStyle = style.secondaryTextStyle,
                            shortcutTextStyle = style.secondaryTextStyle,
                            iconSizeOverride = style.iconSize,
                            iconTextSpacing = style.iconTextSpacing,
                            contentColorOverride = style.itemContentColor,
                            secondaryContentColorOverride = style.secondaryContentColor,
                            ancestorsEnabled = ancestorsEnabled,
                            surface = ActionSurface.DROPDOWN_MENU,
                            iconContent = iconContent,
                            shortcutLabel = shortcutLabel,
                        )
                    }
                }
            }
            is ResolvedActionTreeNode.Group -> {
                node.title?.let { groupTitle ->
                    Text(
                        text = groupTitle,
                        modifier = Modifier.padding(
                            horizontal = style.groupHorizontalPadding,
                            vertical = style.groupVerticalPadding,
                        ),
                        style = style.groupTextStyle ?: MaterialTheme.typography.labelMedium,
                        color = style.groupContentColor ?: MaterialTheme.colorScheme.primary,
                    )
                }
                CascadingMenuNodes(
                    nodes = node.children,
                    path = path,
                    auxiliaryEntries = auxiliaryEntries,
                    state = state,
                    onStateChange = onStateChange,
                    onAction = onAction,
                    iconContent = iconContent,
                    shortcutLabel = shortcutLabel,
                    onLoadMore = onLoadMore,
                    ancestorsEnabled = ancestorsEnabled && node.enabled,
                    style = style,
                )
                node.continuation?.let { continuation ->
                    androidx.compose.material3.DropdownMenuItem(
                        modifier = Modifier.heightIn(min = 34.dp),
                        text = {
                            Text(
                                "Load more",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = MaterialTheme.typography.bodyMedium.fontSize * MenuBarContentScale,
                                    lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * MenuBarContentScale,
                                ),
                            )
                        },
                        onClick = { onLoadMore?.invoke(node.id, continuation) },
                        enabled = ancestorsEnabled && node.enabled && onLoadMore != null,
                    )
                }
            }
            is ResolvedActionTreeNode.Submenu -> {
                if (node.children.isNotEmpty()) {
                    val submenuPath = path + node.id
                    val interaction = remember(node.id, path) { MutableInteractionSource() }
                    val submenuFocusRequester = remember(node.id, path) { FocusRequester() }
                    val childPopupFocusRequester = remember(node.id, path) { FocusRequester() }
                    var wasExpanded by remember(node.id, path) { mutableStateOf(false) }
                    val hovered by interaction.collectIsHoveredAsState()
                    val expanded = state.isSubmenuOpen(submenuPath)

                    LaunchedEffect(expanded) {
                        if (wasExpanded && !expanded) submenuFocusRequester.requestFocus()
                        wasExpanded = expanded
                    }

                    LaunchedEffect(hovered, ancestorsEnabled, node.enabled, submenuPath) {
                        if (hovered && ancestorsEnabled && node.enabled &&
                            !currentState.isSubmenuOpen(submenuPath)
                        ) {
                            onStateChange(currentState.openSubmenu(path, node.id))
                        }
                    }

                    Box(
                        modifier = Modifier
                            .hoverable(interaction)
                            .onKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (event.key) {
                                    forwardKey, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                                        if (!expanded && ancestorsEnabled && node.enabled) {
                                            onStateChange(state.openSubmenu(path, node.id))
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    reverseKey -> {
                                        if (expanded) {
                                            onStateChange(state.closeSubmenu(node.id))
                                            true
                                        } else {
                                            false
                                        }
                                    }
                                    else -> false
                                }
                            },
                    ) {
                        ActionSubmenuItem(
                            node = node,
                            modifier = Modifier.focusRequester(submenuFocusRequester).heightIn(min = style.itemMinHeight),
                            contentPadding = PaddingValues(horizontal = style.itemHorizontalPadding, vertical = style.itemVerticalPadding),
                            textStyle = style.itemTextStyle,
                            onOpen = {
                                onStateChange(
                                    if (expanded) state.closeSubmenu(node.id)
                                    else state.openSubmenu(path, node.id),
                                )
                            },
                            ancestorsEnabled = ancestorsEnabled,
                            expanded = expanded,
                            trailingContent = {
                                val layoutDirection = androidx.compose.ui.platform.LocalLayoutDirection.current
                                Text(
                                    text = if (layoutDirection == LayoutDirection.Ltr) "›" else "‹",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                        )

                        if (expanded) {
                            Popup(
                                popupPositionProvider = CascadingPopupPositionProvider,
                                onDismissRequest = {
                                    onStateChange(state.closeSubmenu(node.id))
                                },
                                properties = PopupProperties(focusable = true),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(style.popupCornerRadius),
                                    color = style.popupContainerColor ?: MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = style.popupContentColor ?: MaterialTheme.colorScheme.onSurface,
                                    tonalElevation = style.popupElevation,
                                    shadowElevation = style.popupElevation,
                                ) {
                                    val focusManager = LocalFocusManager.current
                                    val popupMaxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.72f
                                    LaunchedEffect(expanded) {
                                        childPopupFocusRequester.requestFocus()
                                        focusManager.moveFocus(FocusDirection.Down)
                                    }
                                    Column(
                                        modifier = Modifier
                                            .focusRequester(childPopupFocusRequester)
                                            .focusable()
                                            .focusGroup()
                                            .widthIn(min = MenuBarPopupMinWidth, max = MenuBarPopupMaxWidth)
                                            .width(IntrinsicSize.Max)
                                            .heightIn(max = popupMaxHeight)
                                            .verticalScroll(rememberScrollState())
                                            .onKeyEvent { event ->
                                                if (event.type != KeyEventType.KeyDown) {
                                                    return@onKeyEvent false
                                                }
                                                when (event.key) {
                                                    Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                                                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                                                    Key.Escape, reverseKey -> {
                                                        onStateChange(state.closeDeepestOrMenu())
                                                        true
                                                    }
                                                    else -> false
                                                }
                                            }
                                            .then(if (style.popupWidth != null) Modifier.width(style.popupWidth) else Modifier.widthIn(min = style.popupMinWidth, max = style.popupMaxWidth))
                                            .heightIn(max = style.popupMaxHeight)
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = style.popupHorizontalPadding, vertical = style.popupVerticalPadding),
                                    ) {
                                        CascadingMenuNodes(
                                            nodes = node.children,
                                            path = submenuPath,
                                            auxiliaryEntries = auxiliaryEntries,
                                            state = state,
                                            onStateChange = onStateChange,
                                            onAction = onAction,
                                            iconContent = iconContent,
                                            shortcutLabel = shortcutLabel,
                                            onLoadMore = onLoadMore,
                                            ancestorsEnabled = ancestorsEnabled && node.enabled,
                                            style = style,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            is ResolvedActionTreeNode.Separator -> {
                if (style.popupDividerEnabled) {
                    HorizontalDivider(
                        modifier = Modifier.padding(
                            horizontal = style.popupDividerHorizontalInset,
                            vertical = style.popupDividerVerticalSpacing,
                        ),
                        thickness = style.dividerThickness,
                        color = style.dividerColor ?: MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
            is ResolvedActionTreeNode.Header ->
                Text(
                    text = node.title,
                    modifier = Modifier.padding(
                        horizontal = style.groupHorizontalPadding,
                        vertical = style.groupVerticalPadding,
                    ),
                    style = style.groupTextStyle ?: MaterialTheme.typography.labelMedium,
                    color = style.groupContentColor ?: MaterialTheme.colorScheme.primary,
                )
        }
    }

    while (auxiliaryIndex < localEntries.size) {
        RenderAuxiliaryMenuEntry(localEntries[auxiliaryIndex], style)
        auxiliaryIndex += 1
    }
}

@Composable
private fun RenderAuxiliaryMenuEntry(entry: ActionMenuBarAuxiliaryEntry, style: ActionMenuBarStyle) {
    when (entry) {
        is ActionMenuBarAuxiliaryEntry.Text -> Text(
            text = entry.text,
            modifier = Modifier.padding(horizontal = style.groupHorizontalPadding, vertical = 4.dp),
            style = style.secondaryTextStyle ?: MaterialTheme.typography.bodyMedium,
        )
        is ActionMenuBarAuxiliaryEntry.Status -> Text(
            text = entry.text,
            modifier = Modifier.padding(horizontal = style.groupHorizontalPadding, vertical = 4.dp),
            style = style.secondaryTextStyle ?: MaterialTheme.typography.labelMedium,
            color = when (entry.tone) {
                ActionMenuBarAuxiliaryEntry.Status.Tone.NEUTRAL ->
                    MaterialTheme.colorScheme.onSurfaceVariant
                ActionMenuBarAuxiliaryEntry.Status.Tone.INFO ->
                    MaterialTheme.colorScheme.primary
                ActionMenuBarAuxiliaryEntry.Status.Tone.SUCCESS ->
                    MaterialTheme.colorScheme.tertiary
                ActionMenuBarAuxiliaryEntry.Status.Tone.WARNING ->
                    MaterialTheme.colorScheme.error
                ActionMenuBarAuxiliaryEntry.Status.Tone.ERROR ->
                    MaterialTheme.colorScheme.error
            },
        )
        is ActionMenuBarAuxiliaryEntry.TextField -> OutlinedTextField(
            value = entry.value,
            onValueChange = entry.onValueChange,
            modifier = Modifier.padding(horizontal = style.groupHorizontalPadding, vertical = 4.dp),
            enabled = entry.enabled,
            singleLine = entry.singleLine,
            label = entry.label?.let { value -> { Text(value) } },
            placeholder = entry.placeholder?.let { value -> { Text(value) } },
        )
        is ActionMenuBarAuxiliaryEntry.Custom -> entry.content()
    }
}

/** Places the root menu below its trigger and clamps it to the available window. */
internal object RootMenuPopupPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val preferredX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left
        } else {
            anchorBounds.right - popupContentSize.width
        }
        val x = preferredX.coerceIn(0, maxX)
        val below = anchorBounds.bottom
        val above = anchorBounds.top - popupContentSize.height
        val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
        val y = if (below + popupContentSize.height <= windowSize.height || above < 0) {
            below.coerceIn(0, maxY)
        } else {
            above.coerceIn(0, maxY)
        }
        return IntOffset(x, y)
    }
}

/** Places child menus on the logical forward side and flips at either window edge. */
internal object CascadingPopupPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val forwardX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.right
        } else {
            anchorBounds.left - popupContentSize.width
        }
        val backwardX = if (layoutDirection == LayoutDirection.Ltr) {
            anchorBounds.left - popupContentSize.width
        } else {
            anchorBounds.right
        }
        val preferredFits = forwardX >= 0 &&
            forwardX + popupContentSize.width <= windowSize.width
        val x = (if (preferredFits) forwardX else backwardX)
            .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
        val y = anchorBounds.top.coerceIn(
            0,
            (windowSize.height - popupContentSize.height).coerceAtLeast(0),
        )
        return IntOffset(x, y)
    }
}
