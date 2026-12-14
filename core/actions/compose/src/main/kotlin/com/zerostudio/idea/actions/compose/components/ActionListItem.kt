package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Badge
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.theme.actionStyle
import com.zerostudio.idea.actions.compose.theme.toComposeColor
import com.zerostudio.idea.actions.compose.theme.toShape
import com.zerostudio.idea.actions.compose.theme.toTextStyle
import com.zerostudio.idea.actions.compose.theme.toComposeOverflow
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState

/**
 * Material3 action row. Visibility, enabled/checked/loading/progress state are consumed from the
 * immutable resolver snapshot; the component never evaluates a handler or stores business state.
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
    val enabled = state.isInteractable && onClick != null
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
        onClick = { onClick?.invoke() },
        enabled = enabled,
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                role = Role.Button
                selected = state.checked
                stateDescription = when {
                    state.indeterminate -> "Partially checked"
                    state.checked -> "Checked"
                    else -> "Not checked"
                }
                contentDescription = definition.accessibilityLabel ?: definition.title
            },
        shape = style.toShape(),
        color = style.colors.container.toComposeColor(),
        contentColor = contentColor,
        tonalElevation = style.shape.elevationDp.dp,
    ) {
        Column(
            modifier = Modifier
                .defaultMinSize(minHeight = maxOf(style.layout.minHeightDp.dp, 48.dp))
                .padding(
                    horizontal = style.layout.horizontalPaddingDp.dp,
                    vertical = style.layout.verticalPaddingDp.dp,
                ),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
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
                if (trailingContent != null) {
                    Spacer(Modifier.width(8.dp))
                    trailingContent()
                } else if (state.loading) {
                    Spacer(Modifier.width(8.dp))
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }

            if (progress != null) {
                Spacer(Modifier.size(6.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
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
