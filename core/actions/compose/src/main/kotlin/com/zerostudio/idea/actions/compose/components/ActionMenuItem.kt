package com.zerostudio.idea.actions.compose.components
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.actionProgressStyle
import com.zerostudio.idea.actions.compose.theme.actionFeedbackColorsOverride
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Material 3 menu-row renderer for one already-resolved Action.
 *
 * Visibility, parent-group enablement, state evaluation and dispatch ownership remain with the
 * tree/host. The row only translates the immutable definition/state into Material semantics.
 */
@Composable
fun ActionMenuItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    textStyle: TextStyle? = null,
    supportingTextStyle: TextStyle? = null,
    shortcutTextStyle: TextStyle? = null,
    iconSizeOverride: Dp? = null,
    iconTextSpacing: Dp = 8.dp,
    contentColorOverride: Color? = null,
    secondaryContentColorOverride: Color? = null,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.DROPDOWN_MENU,
    iconContent: ActionIconContent? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
) {
    ActionMenuItemContent(
        node = node,
        onClick = onClick,
        modifier = modifier,
        contentPadding = contentPadding,
        textStyle = textStyle,
        supportingTextStyle = supportingTextStyle,
        shortcutTextStyle = shortcutTextStyle,
        iconSizeOverride = iconSizeOverride,
        iconTextSpacing = iconTextSpacing,
        contentColorOverride = contentColorOverride,
        secondaryContentColorOverride = secondaryContentColorOverride,
        ancestorsEnabled = ancestorsEnabled,
        surface = surface,
        iconContent = iconContent,
        shortcutLabel = shortcutLabel,
        selectionKind = node.definition.presentationKind.takeIf {
            it == ActionPresentationKind.CHECKBOX_MENU_ITEM ||
                it == ActionPresentationKind.RADIO_MENU_ITEM ||
                it == ActionPresentationKind.SWITCH_MENU_ITEM
        },
    )
}

/** Explicit checkbox menu item; the ActionState remains authoritative and host-owned. */
@Composable
fun ActionCheckboxMenuItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    textStyle: TextStyle? = null,
    supportingTextStyle: TextStyle? = null,
    shortcutTextStyle: TextStyle? = null,
    iconSizeOverride: Dp? = null,
    iconTextSpacing: Dp = 8.dp,
    contentColorOverride: Color? = null,
    secondaryContentColorOverride: Color? = null,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.DROPDOWN_MENU,
    iconContent: ActionIconContent? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
) {
    require(node.definition.presentationKind == ActionPresentationKind.CHECKBOX_MENU_ITEM) {
        "ActionCheckboxMenuItem requires CHECKBOX_MENU_ITEM"
    }
    ActionMenuItemContent(
        node = node,
        onClick = onClick,
        modifier = modifier,
        contentPadding = contentPadding,
        textStyle = textStyle,
        supportingTextStyle = supportingTextStyle,
        shortcutTextStyle = shortcutTextStyle,
        iconSizeOverride = iconSizeOverride,
        iconTextSpacing = iconTextSpacing,
        contentColorOverride = contentColorOverride,
        secondaryContentColorOverride = secondaryContentColorOverride,
        ancestorsEnabled = ancestorsEnabled,
        surface = surface,
        iconContent = iconContent,
        shortcutLabel = shortcutLabel,
        selectionKind = ActionPresentationKind.CHECKBOX_MENU_ITEM,
    )
}

/** Explicit switch menu item. The checked value is immutable host-published ActionState. */
@Composable
fun ActionSwitchMenuItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    textStyle: TextStyle? = null,
    supportingTextStyle: TextStyle? = null,
    shortcutTextStyle: TextStyle? = null,
    iconSizeOverride: Dp? = null,
    iconTextSpacing: Dp = 8.dp,
    contentColorOverride: Color? = null,
    secondaryContentColorOverride: Color? = null,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.DROPDOWN_MENU,
    iconContent: ActionIconContent? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
) {
    require(node.definition.presentationKind == ActionPresentationKind.SWITCH_MENU_ITEM) {
        "ActionSwitchMenuItem requires SWITCH_MENU_ITEM"
    }
    ActionMenuItemContent(
        node = node,
        onClick = onClick,
        modifier = modifier,
        contentPadding = contentPadding,
        textStyle = textStyle,
        supportingTextStyle = supportingTextStyle,
        shortcutTextStyle = shortcutTextStyle,
        iconSizeOverride = iconSizeOverride,
        iconTextSpacing = iconTextSpacing,
        contentColorOverride = contentColorOverride,
        secondaryContentColorOverride = secondaryContentColorOverride,
        ancestorsEnabled = ancestorsEnabled,
        surface = surface,
        iconContent = iconContent,
        shortcutLabel = shortcutLabel,
        selectionKind = ActionPresentationKind.SWITCH_MENU_ITEM,
    )
}

/** Explicit radio menu item; group exclusivity is validated by the RadioMenu template. */
@Composable
fun ActionRadioMenuItem(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
    textStyle: TextStyle? = null,
    supportingTextStyle: TextStyle? = null,
    shortcutTextStyle: TextStyle? = null,
    iconSizeOverride: Dp? = null,
    iconTextSpacing: Dp = 8.dp,
    contentColorOverride: Color? = null,
    secondaryContentColorOverride: Color? = null,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.DROPDOWN_MENU,
    iconContent: ActionIconContent? = null,
    shortcutLabel: ((ActionDefinition) -> String?)? = null,
) {
    require(node.definition.presentationKind == ActionPresentationKind.RADIO_MENU_ITEM) {
        "ActionRadioMenuItem requires RADIO_MENU_ITEM"
    }
    ActionMenuItemContent(
        node = node,
        onClick = onClick,
        modifier = modifier,
        contentPadding = contentPadding,
        textStyle = textStyle,
        supportingTextStyle = supportingTextStyle,
        shortcutTextStyle = shortcutTextStyle,
        iconSizeOverride = iconSizeOverride,
        iconTextSpacing = iconTextSpacing,
        contentColorOverride = contentColorOverride,
        secondaryContentColorOverride = secondaryContentColorOverride,
        ancestorsEnabled = ancestorsEnabled,
        surface = surface,
        iconContent = iconContent,
        shortcutLabel = shortcutLabel,
        selectionKind = ActionPresentationKind.RADIO_MENU_ITEM,
    )
}

@Composable
private fun ActionMenuItemContent(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier,
    contentPadding: PaddingValues,
    textStyle: TextStyle?,
    supportingTextStyle: TextStyle?,
    shortcutTextStyle: TextStyle?,
    iconSizeOverride: Dp?,
    iconTextSpacing: Dp,
    contentColorOverride: Color?,
    secondaryContentColorOverride: Color?,
    ancestorsEnabled: Boolean,
    surface: ActionSurface,
    iconContent: ActionIconContent?,
    shortcutLabel: ((ActionDefinition) -> String?)?,
    selectionKind: ActionPresentationKind?,
) {
    if (!node.state.visible) return

    val definition = node.definition
    val state = node.state
    if (selectionKind != null) {
        rememberActionSelectionHaptics(
            identity = definition.id,
            selected = state.checked,
            toggle = selectionKind == ActionPresentationKind.CHECKBOX_MENU_ITEM ||
                selectionKind == ActionPresentationKind.SWITCH_MENU_ITEM,
        )
    }
    val enabled = ancestorsEnabled && state.isInteractable
    val style = actionStyle(definition, surface)
    val shortcut = shortcutLabel?.invoke(definition)?.takeIf(String::isNotBlank)
    val actionIcon = definition.icon
    val badgeText = state.badge
    val disabledReason = state.disabledReason
        ?: if (!ancestorsEnabled) "Parent action group is disabled" else null
    val hasProgress = state.loading || state.progress != null
    val progressStyle = actionProgressStyle()
    val feedbackColors = actionFeedbackColorsOverride()
    val showTrailingProgress = hasProgress && progressStyle != ActionProgressStyle.LINEAR
    val supporting = state.progressText ?: state.subtitle ?: definition.subtitle
    val itemHeight = if (supporting.isNullOrBlank() && !hasProgress) {
        MENU_ITEM_COMPACT_HEIGHT
    } else {
        MENU_ITEM_EXPANDED_HEIGHT
    }
    val compactTextStyle = style.toTextStyle().let { textStyle ->
        textStyle.copy(
            fontSize = textStyle.fontSize * MENU_ITEM_CONTENT_SCALE,
            lineHeight = textStyle.lineHeight * MENU_ITEM_CONTENT_SCALE,
        )
    }

    DropdownMenuItem(
        modifier = modifier.height(itemHeight).semantics {
            contentDescription = buildString {
                append(definition.accessibilityLabel ?: definition.title)
                shortcut?.let { append(", shortcut ").append(it) }
            }
            when (selectionKind) {
                ActionPresentationKind.CHECKBOX_MENU_ITEM -> {
                    role = Role.Checkbox
                    toggleableState = when {
                        state.indeterminate -> ToggleableState.Indeterminate
                        state.checked -> ToggleableState.On
                        else -> ToggleableState.Off
                    }
                }
                ActionPresentationKind.RADIO_MENU_ITEM -> {
                    role = Role.RadioButton
                    selected = state.checked
                }
                ActionPresentationKind.SWITCH_MENU_ITEM -> {
                    role = Role.Switch
                    toggleableState = if (state.checked) ToggleableState.On else ToggleableState.Off
                }
                else -> Unit
            }
            when {
                hasProgress -> stateDescription = state.progressText ?: state.progress
                    ?.let { "In progress: ${(it * 100).toInt()} percent" }
                    ?: "In progress"
                disabledReason != null -> stateDescription = disabledReason
            }
        },
        contentPadding = PaddingValues(horizontal = MENU_ITEM_HORIZONTAL_PADDING, vertical = 0.dp),
        text = {
            Column {
                Text(
                    text = definition.title,
                    style = textStyle ?: style.toTextStyle(),
                    maxLines = style.typography.maxLines,
                    overflow = style.typography.overflow.toComposeOverflow(),
                    color = when {
                        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                        definition.destructive -> MaterialTheme.colorScheme.error
                        else -> contentColorOverride ?: MaterialTheme.colorScheme.onSurface
                    },
                )
                if (!supporting.isNullOrBlank()) {
                    Text(
                        text = supporting,
                        style = supportingTextStyle ?: MaterialTheme.typography.bodySmall,
                        color = secondaryContentColorOverride ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (hasProgress && progressStyle == ActionProgressStyle.LINEAR) {
                    ActionProgressIndicator(
                        progress = state.progress,
                        style = ActionProgressStyle.LINEAR,
                        status = ActionFeedbackStatus.RUNNING,
                        feedbackColors = feedbackColors,
                        showPercentage = state.progress != null,
                    )
                }
            }
        },
        onClick = onClick,
        enabled = enabled,
        contentPadding = contentPadding,
        leadingIcon = if (actionIcon != null && iconContent != null) {
            {
                iconContent.Content(
                    actionIcon,
                    Modifier.size(iconSizeOverride ?: style.layout.iconSizeDp.dp),
                    null,
                )
            }
        } else null,
        trailingIcon = if (
            selectionKind != null || showTrailingProgress || !badgeText.isNullOrBlank() || shortcut != null
        ) {
            {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(iconTextSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when (selectionKind) {
                        ActionPresentationKind.CHECKBOX_MENU_ITEM -> Checkbox(
                            modifier = Modifier.size(18.dp),
                            checked = state.checked,
                            onCheckedChange = null,
                            enabled = enabled,
                        )
                        ActionPresentationKind.RADIO_MENU_ITEM -> RadioButton(
                            modifier = Modifier.size(18.dp),
                            selected = state.checked,
                            onClick = null,
                            enabled = enabled,
                        )
                        ActionPresentationKind.SWITCH_MENU_ITEM -> Switch(
                            modifier = Modifier.size(width = 30.dp, height = 18.dp),
                            checked = state.checked,
                            onCheckedChange = null,
                            enabled = enabled,
                        )
                        else -> when {
                            showTrailingProgress -> ActionProgressIndicator(
                                progress = state.progress,
                                modifier = Modifier.size(16.dp),
                                style = progressStyle,
                                status = ActionFeedbackStatus.RUNNING,
                                feedbackColors = feedbackColors,
                                showPercentage = false,
                                indicatorSize = 16.dp,
                                strokeWidth = 1.6.dp,
                            )
                            !badgeText.isNullOrBlank() -> androidx.compose.material3.Badge { Text(badgeText) }
                        }
                    }
                    if (showTrailingProgress && selectionKind != null) {
                        ActionProgressIndicator(
                            progress = state.progress,
                            modifier = Modifier.size(16.dp),
                            style = progressStyle,
                            status = ActionFeedbackStatus.RUNNING,
                            feedbackColors = feedbackColors,
                            showPercentage = false,
                            indicatorSize = 16.dp,
                            strokeWidth = 1.6.dp,
                        )
                    }
                    shortcut?.let {
                        Text(
                            text = it,
                            style = shortcutTextStyle ?: MaterialTheme.typography.labelMedium,
                            color = secondaryContentColorOverride ?: MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else null,
    )
}

private const val MENU_ITEM_CONTENT_SCALE = 0.8f
private val MENU_ITEM_COMPACT_HEIGHT = 38.dp
private val MENU_ITEM_EXPANDED_HEIGHT = 46.dp
private val MENU_ITEM_HORIZONTAL_PADDING = 8.dp
