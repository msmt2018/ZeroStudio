package com.zerostudio.idea.actions.compose.components
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeColor
import com.zerostudio.idea.actions.compose.theme.toShape
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState

private val MinimumActionListItemHeight = 48.dp
private val MinimumTrailingActionTarget = 48.dp

/**
 * Material3 action row. Visibility, enabled/checked/loading/progress state are consumed from the
 * immutable resolver snapshot; the component never evaluates a handler or stores business state.
 *
 * The primary action and trailing slot are separate hit regions. A trailing IconButton or other
 * control therefore cannot bubble into the row's primary action.
 */
@Composable
fun ActionListItem(
    definition: ActionDefinition,
    state: ActionState,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    surface: ActionSurface = ActionSurface.OVERFLOW_MENU,
    iconContent: ActionIconContent? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    if (!state.visible) return

    val style = actionStyle(definition, surface)
    if (definition.presentationKind == ActionPresentationKind.CHECKBOX_MENU_ITEM ||
        definition.presentationKind == ActionPresentationKind.SWITCH_MENU_ITEM) {
        rememberActionSelectionHaptics(identity = definition.id, selected = state.checked)
    }
    val busy = state.isBusy
    val enabled = state.isInteractable && !busy && onClick != null
    val supportingText = state.subtitle ?: definition.subtitle ?: definition.description
    val badge = state.badge
    val progress = state.progress
    val progressText = state.progressText
    val contentColor = if (enabled) {
        style.colors.content.toComposeColor()
    } else {
        style.colors.disabledContent?.toComposeColor()
            ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }
    val supportingColor = if (enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = style.toShape(),
        color = style.colors.container.toComposeColor(),
        contentColor = contentColor,
        tonalElevation = style.shape.elevationDp.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = style.layout.verticalPaddingDp.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    onClick = { onClick?.invoke() },
                    enabled = enabled,
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(
                            minHeight = maxOf(style.layout.minHeightDp.dp, MinimumActionListItemHeight),
                        )
                        .semantics {
                            contentDescription = definition.accessibilityLabel ?: definition.title
                            when (definition.presentationKind) {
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
                                    toggleableState = if (state.checked) {
                                        ToggleableState.On
                                    } else {
                                        ToggleableState.Off
                                    }
                                }
                                else -> {
                                    role = Role.Button
                                    selected = state.checked
                                }
                            }
                            when {
                                busy -> stateDescription = progressText
                                    ?: progress?.let { "In progress: ${(it * 100).toInt()} percent" }
                                    ?: "In progress"
                                !enabled -> state.disabledReason?.let { stateDescription = it }
                            }
                        },
                    shape = style.toShape(),
                    color = Color.Transparent,
                    contentColor = contentColor,
                    tonalElevation = 0.dp,
                ) {
                    Row(
                        modifier = Modifier.padding(
                            horizontal = style.layout.horizontalPaddingDp.dp,
                            vertical = style.layout.verticalPaddingDp.dp,
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = definition.icon
                        if (icon != null && iconContent != null) {
                            iconContent.Content(
                                icon = icon,
                                modifier = Modifier.size(style.layout.iconSizeDp.dp),
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(style.layout.contentSpacingDp.dp))
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = definition.title,
                                style = style.toTextStyle(),
                                maxLines = style.typography.maxLines,
                                overflow = style.typography.overflow.toComposeOverflow(),
                            )
                            if (!supportingText.isNullOrBlank()) {
                                Text(
                                    text = supportingText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = supportingColor,
                                    maxLines = 2,
                                )
                            }
                        }

                        if (!badge.isNullOrBlank()) {
                            Spacer(Modifier.width(8.dp))
                            Badge { Text(badge) }
                        }
                    }
                }

                if (trailingContent != null) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = MinimumTrailingActionTarget,
                                minHeight = MinimumTrailingActionTarget,
                            )
                            .padding(
                                start = 8.dp,
                                end = style.layout.horizontalPaddingDp.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        trailingContent()
                    }
                } else if (state.loading) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(
                                minWidth = MinimumTrailingActionTarget,
                                minHeight = MinimumTrailingActionTarget,
                            )
                            .padding(
                                start = 8.dp,
                                end = style.layout.horizontalPaddingDp.dp,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        ActionProgressIndicator(
                            progress = progress,
                            modifier = Modifier.size(20.dp),
                            style = ActionProgressStyle.CIRCULAR,
                            showPercentage = false,
                            indicatorSize = 20.dp,
                            strokeWidth = 2.dp,
                        )
                    }
                }
            }

            if (progress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = style.layout.horizontalPaddingDp.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    ActionProgressIndicator(
                        progress = progress,
                        modifier = Modifier.fillMaxWidth(),
                        style = ActionProgressStyle.LINEAR,
                        showPercentage = false,
                    )
                    if (!progressText.isNullOrBlank()) {
                        Text(
                            text = progressText,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}
