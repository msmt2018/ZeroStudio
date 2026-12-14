package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.interaction.actionPressedScale
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeColor
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState

private val MinimumActionTouchTarget = 48.dp

@Composable
fun ActionButton(
    definition: ActionDefinition,
    state: ActionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    surface: ActionSurface = ActionSurface.TOOLBAR,
    iconContent: ActionIconContent? = null,
) {
    if (!state.visible) return
    val style = actionStyle(definition, surface)
    val interactionSource = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick = onClick,
        enabled = state.isInteractable,
        modifier = modifier
            .defaultMinSize(
                minWidth = maxOf(style.layout.minWidthDp.dp, MinimumActionTouchTarget),
                minHeight = maxOf(style.layout.minHeightDp.dp, MinimumActionTouchTarget),
            )
            .actionPressedScale(interactionSource, state.isInteractable)
            .semantics {
                contentDescription = definition.accessibilityLabel ?: definition.title
            },
        interactionSource = interactionSource,
        contentPadding = PaddingValues(
            horizontal = style.layout.horizontalPaddingDp.dp,
            vertical = style.layout.verticalPaddingDp.dp,
        ),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = style.colors.container.toComposeColor(),
            contentColor = style.colors.content.toComposeColor(),
            disabledContainerColor = style.colors.disabledContainer?.toComposeColor()
                ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            disabledContentColor = style.colors.disabledContent?.toComposeColor()
                ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.layout.contentSpacingDp.dp),
        ) {
            val icon = definition.icon
            if (icon != null && iconContent != null) {
                iconContent.Content(
                    icon = icon,
                    modifier = Modifier.size(style.layout.iconSizeDp.dp),
                    contentDescription = null,
                )
            }
            Text(
                text = definition.title,
                style = style.toTextStyle(),
                maxLines = style.typography.maxLines,
                overflow = style.typography.overflow.toComposeOverflow(),
            )
        }
    }
}

@Composable
fun ActionIconButton(
    definition: ActionDefinition,
    state: ActionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    surface: ActionSurface = ActionSurface.TOOLBAR,
    iconContent: ActionIconContent? = null,
) {
    if (!state.visible) return
    val style = actionStyle(definition, surface)
    val interactionSource = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        enabled = state.isInteractable,
        interactionSource = interactionSource,
        modifier = modifier
            .defaultMinSize(
                minWidth = MinimumActionTouchTarget,
                minHeight = MinimumActionTouchTarget,
            )
            .actionPressedScale(interactionSource, state.isInteractable)
            .semantics {
                contentDescription = definition.accessibilityLabel ?: definition.title
            },
    ) {
        val icon = definition.icon
        if (icon != null && iconContent != null) {
            iconContent.Content(
                icon = icon,
                modifier = Modifier.size(style.layout.iconSizeDp.dp),
                contentDescription = definition.accessibilityLabel ?: definition.title,
            )
        } else {
            Text(
                text = definition.title.take(1).uppercase(),
                style = style.toTextStyle(),
                modifier = Modifier.padding(2.dp),
            )
        }
    }
}
