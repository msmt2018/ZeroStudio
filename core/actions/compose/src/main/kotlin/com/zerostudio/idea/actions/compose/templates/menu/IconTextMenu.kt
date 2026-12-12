package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpOffset
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/** Host platform used only to format semantic shortcut modifiers for display. */
enum class ShortcutDisplayPlatform { ANDROID, WINDOWS, LINUX, APPLE }

/**
 * Icon-and-text dropdown template.
 *
 * The menu uses the common Action dropdown renderer for visibility, state, icon, group,
 * pagination and dispatch semantics. Shortcut alternatives are already priority ordered by
 * ActionDefinition; the highest-priority binding is displayed without changing execution routing.
 */
@Composable
fun IconTextMenu(
    snapshot: ActionTreeSnapshot,
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    onAction: (ResolvedActionTreeNode.Action) -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset.Zero,
    iconContent: ActionIconContent? = null,
    onLoadMore: ((ActionNodeId, DynamicGroupContinuation) -> Unit)? = null,
    platform: ShortcutDisplayPlatform = ShortcutDisplayPlatform.ANDROID,
    header: (@Composable ColumnScope.() -> Unit)? = null,
    footer: (@Composable ColumnScope.() -> Unit)? = null,
) {
    ActionMenuTemplate(
        snapshot = snapshot,
        kind = ActionMenuTemplateKind.ICON_TEXT,
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        onAction = onAction,
        modifier = modifier,
        offset = offset,
        iconContent = iconContent,
        onLoadMore = onLoadMore,
        header = header,
        footer = footer,
        shortcutLabel = { definition -> definition.primaryShortcutLabel(platform) },
    )
}

/** Formats the primary shortcut only; the full alternative list remains available in Core. */
internal fun ActionDefinition.primaryShortcutLabel(platform: ShortcutDisplayPlatform): String? =
    if (!supportsShortcut) null else shortcuts.firstOrNull()?.let { formatShortcut(it, platform) }

internal fun formatShortcut(shortcut: Shortcut, platform: ShortcutDisplayPlatform): String =
    shortcut.strokes.joinToString(separator = "  ") { stroke -> formatStroke(stroke, platform) }

private fun formatStroke(stroke: ShortcutStroke, platform: ShortcutDisplayPlatform): String {
    val modifierOrder = if (platform == ShortcutDisplayPlatform.APPLE) {
        listOf(
            ShortcutModifier.META,
            ShortcutModifier.CTRL,
            ShortcutModifier.ALT,
            ShortcutModifier.SHIFT,
            ShortcutModifier.ALT_GRAPH,
        )
    } else {
        listOf(
            ShortcutModifier.CTRL,
            ShortcutModifier.ALT,
            ShortcutModifier.SHIFT,
            ShortcutModifier.META,
            ShortcutModifier.ALT_GRAPH,
        )
    }
    val modifierLabels = modifierOrder.filter(stroke.modifiers::contains).map { modifier ->
        when (platform) {
            ShortcutDisplayPlatform.APPLE -> when (modifier) {
                ShortcutModifier.CTRL -> "⌃"
                ShortcutModifier.ALT -> "⌥"
                ShortcutModifier.SHIFT -> "⇧"
                ShortcutModifier.META -> "⌘"
                ShortcutModifier.ALT_GRAPH -> "AltGr"
            }
            else -> when (modifier) {
                ShortcutModifier.CTRL -> "Ctrl"
                ShortcutModifier.ALT -> "Alt"
                ShortcutModifier.SHIFT -> "Shift"
                ShortcutModifier.META -> "Meta"
                ShortcutModifier.ALT_GRAPH -> "AltGr"
            }
        }
    }
    val keyLabel = when (stroke.key) {
        in ShortcutKey.A..ShortcutKey.Z -> stroke.key.name
        in ShortcutKey.DIGIT_0..ShortcutKey.DIGIT_9 -> stroke.key.name.removePrefix("DIGIT_")
        ShortcutKey.ENTER -> "Enter"
        ShortcutKey.ESCAPE -> "Esc"
        ShortcutKey.SPACE -> "Space"
        ShortcutKey.TAB -> "Tab"
        ShortcutKey.BACKSPACE -> "Backspace"
        ShortcutKey.DELETE -> "Delete"
        ShortcutKey.INSERT -> "Insert"
        ShortcutKey.HOME -> "Home"
        ShortcutKey.END -> "End"
        ShortcutKey.PAGE_UP -> "Page Up"
        ShortcutKey.PAGE_DOWN -> "Page Down"
        ShortcutKey.ARROW_UP -> "↑"
        ShortcutKey.ARROW_DOWN -> "↓"
        ShortcutKey.ARROW_LEFT -> "←"
        ShortcutKey.ARROW_RIGHT -> "→"
        ShortcutKey.PLUS -> "+"
        ShortcutKey.MINUS -> "-"
        ShortcutKey.EQUALS -> "="
        ShortcutKey.COMMA -> ","
        ShortcutKey.PERIOD -> "."
        ShortcutKey.SLASH -> "/"
        ShortcutKey.BACKSLASH -> "\\"
        ShortcutKey.SEMICOLON -> ";"
        ShortcutKey.APOSTROPHE -> "'"
        ShortcutKey.LEFT_BRACKET -> "["
        ShortcutKey.RIGHT_BRACKET -> "]"
        ShortcutKey.GRAVE -> "`"
        else -> stroke.key.name
    }
    return if (platform == ShortcutDisplayPlatform.APPLE) {
        modifierLabels.joinToString(separator = "") + keyLabel
    } else {
        (modifierLabels + keyLabel).joinToString(separator = "+")
    }
}
