package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeColor
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.compose.theme.toShape
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Action row with an explicit operation status projection.
 *
 * Status is supplied by the host because ActionState intentionally models interaction/progress
 * rather than inventing a second execution lifecycle. This component does not infer success from
 * progress values and does not mutate the resolved Action snapshot.
 */
@Composable
fun ActionStatusItem(
    node: ResolvedActionTreeNode.Action,
    status: ActionFeedbackStatus,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    ancestorsEnabled: Boolean = true,
    surface: ActionSurface = ActionSurface.OVERFLOW_MENU,
    iconContent: ActionIconContent? = null,
    statusStyle: ActionStatusIndicatorStyle = ActionStatusIndicatorStyle.INLINE,
    statusLabel: String? = null,
    feedbackColors: ActionFeedbackColors? = null,
) {
    val definition = node.definition
    val state = node.state
    if (!state.visible) return

    val style = actionStyle(definition, surface)
    val enabled = ancestorsEnabled && state.isInteractable && onClick != null
    val supporting = state.subtitle ?: definition.subtitle ?: definition.description
    val disabledReason = state.disabledReason
        ?: if (!ancestorsEnabled) "Parent action group is disabled" else null
    val modifierWithSemantics = modifier
        .fillMaxWidth()
        .semantics {
            contentDescription = definition.accessibilityLabel ?: definition.title
            when {
                state.isBusy -> stateDescription = state.progressText ?: state.progress
                    ?.let { "In progress: ${(it * 100).toInt()} percent" }
                    ?: "In progress"
                disabledReason != null -> stateDescription = disabledReason
            }
        }

    val content: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(
                horizontal = style.layout.horizontalPaddingDp.dp,
                vertical = style.layout.verticalPaddingDp.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(style.layout.contentSpacingDp.dp),
        ) {
            val icon = definition.icon
            if (icon != null && iconContent != null) {
                iconContent.Content(icon, Modifier.size(style.layout.iconSizeDp.dp), null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = definition.title,
                    style = style.toTextStyle(),
                    maxLines = style.typography.maxLines,
                    overflow = style.typography.overflow.toComposeOverflow(),
                )
                if (!supporting.isNullOrBlank()) {
                    Text(
                        text = supporting,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            ActionStatusIndicator(
                status = status,
                style = statusStyle,
                label = statusLabel,
                colors = feedbackColors,
            )
        }
    }

    val containerColor = style.colors.container.toComposeColor()
    val contentColor = if (enabled || onClick == null) style.colors.content.toComposeColor()
        else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    if (onClick == null) {
        Surface(
            modifier = modifierWithSemantics,
            shape = style.toShape(),
            color = containerColor,
            contentColor = contentColor,
            tonalElevation = style.shape.elevationDp.dp,
            content = content,
        )
    } else {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = modifierWithSemantics,
            shape = style.toShape(),
            color = containerColor,
            contentColor = contentColor,
            tonalElevation = style.shape.elevationDp.dp,
            content = content,
        )
    }
}
