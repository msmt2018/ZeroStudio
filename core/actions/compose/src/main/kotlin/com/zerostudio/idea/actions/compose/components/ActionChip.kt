package com.zerostudio.idea.actions.compose.components
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.zerostudio.idea.actions.compose.interaction.rememberActionSelectionHaptics

import androidx.compose.material3.Badge
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Action-aware Material 3 filter chip.
 *
 * Selection is read exclusively from the resolved immutable ActionState. The composable does not
 * mutate checked state or retain an Action handler; the host publishes the next snapshot after
 * [onClick] is dispatched. Visibility, task ownership and execution remain outside this renderer.
 */
@Composable
fun ActionChip(
    node: ResolvedActionTreeNode.Action,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ancestorsEnabled: Boolean = true,
    iconContent: ActionIconContent? = null,
    surface: ActionSurface = ActionSurface.QUICK_ACTIONS,
) {
    require(node.definition.presentationKind == ActionPresentationKind.CHIP) {
        "ActionChip requires CHIP presentation"
    }
    val definition = node.definition
    val state = node.state
    rememberActionSelectionHaptics(identity = definition.id, selected = state.checked)
    val busy = state.isBusy
    val progress = state.progress
    if (!state.visible) return
    require(!state.indeterminate) {
        "ActionChip does not support indeterminate selection state"
    }

    val enabled = ancestorsEnabled && state.isInteractable
    val style = actionStyle(definition, surface)
    val actionIcon = definition.icon
    val badgeText = state.badge
    val description = definition.accessibilityLabel ?: definition.title
    val disabledReason = state.disabledReason
        ?: if (!ancestorsEnabled) "Parent action group is disabled" else null

    FilterChip(
        selected = state.checked,
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .semantics {
                contentDescription = description
                when {
                    busy -> stateDescription = state.progressText ?: progress
                        ?.let { "In progress: ${(it * 100).toInt()} percent" }
                        ?: "In progress"
                    disabledReason != null -> stateDescription = disabledReason
                }
            },
        label = {
            Text(
                text = definition.title,
                style = style.toTextStyle(),
                maxLines = style.typography.maxLines,
                overflow = style.typography.overflow.toComposeOverflow(),
                color = if (definition.destructive && enabled) {
                    MaterialTheme.colorScheme.error
                } else {
                    Color.Unspecified
                },
            )
        },
        leadingIcon = if (actionIcon != null && iconContent != null) {
            {
                iconContent.Content(actionIcon, Modifier.size(style.layout.iconSizeDp.dp), null)
            }
        } else null,
        trailingIcon = when {
            busy -> {
                {
                    ActionProgressIndicator(
                        progress = progress,
                        modifier = Modifier.size(16.dp),
                        style = ActionProgressStyle.CIRCULAR,
                        showPercentage = false,
                        indicatorSize = 16.dp,
                        strokeWidth = 2.dp,
                    )
                }
            }
            !badgeText.isNullOrBlank() -> {
                { Badge { Text(badgeText) } }
            }
            else -> null
        },
    )
}
