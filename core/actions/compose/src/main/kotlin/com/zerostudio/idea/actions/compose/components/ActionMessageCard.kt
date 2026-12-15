package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.core.result.ActionMessage

enum class ActionMessageStyle { INLINE, COMPACT, BANNER, CARD }

/**
 * Severity-aware Action result message renderer.
 *
 * The message is immutable input. Dismissal and follow-up controls are host intents; this
 * component owns no timeout, navigation, persistence, or Action execution.
 */
@Composable
fun ActionMessageCard(
    message: ActionMessage,
    modifier: Modifier = Modifier,
    title: String? = null,
    style: ActionMessageStyle = ActionMessageStyle.BANNER,
    colors: ActionFeedbackColors? = null,
    dismissLabel: String = "Dismiss",
    onDismiss: (() -> Unit)? = null,
    actionContent: (@Composable () -> Unit)? = null,
) {
    require(title == null || title.isNotBlank()) { "Message title cannot be blank" }
    require(dismissLabel.isNotBlank()) { "Dismiss label cannot be blank" }
    val palette = colors ?: actionFeedbackColors()
    val status = message.severity.toFeedbackStatus()
    val statusColor = palette.colorFor(status)
    val containerColor = when (style) {
        ActionMessageStyle.INLINE -> Color.Transparent
        ActionMessageStyle.COMPACT, ActionMessageStyle.BANNER -> palette.containerColorFor(status)
        ActionMessageStyle.CARD -> MaterialTheme.colorScheme.surfaceVariant
    }
    val border = when (style) {
        ActionMessageStyle.INLINE -> null
        ActionMessageStyle.CARD -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ActionMessageStyle.COMPACT, ActionMessageStyle.BANNER ->
            BorderStroke(1.dp, statusColor.copy(alpha = 0.32f))
    }
    Surface(
        modifier = modifier.semantics {
            contentDescription = if (title == null) message.text else title + ": " + message.text
            stateDescription = status.messageStateLabel()
        },
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(if (style == ActionMessageStyle.COMPACT) 8.dp else 12.dp),
        border = border,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (style == ActionMessageStyle.COMPACT) 10.dp else 14.dp,
                vertical = if (style == ActionMessageStyle.COMPACT) 8.dp else 12.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActionFeedbackGlyph(
                status = status,
                style = ActionFeedbackGlyphStyle.SYMBOL,
                colors = palette,
                size = 20.dp,
                label = status.messageStateLabel(),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleSmall)
                Text(message.text, style = MaterialTheme.typography.bodyMedium)
            }
            actionContent?.invoke()
            if (onDismiss != null) TextButton(onClick = onDismiss) { Text(dismissLabel) }
        }
    }
}

private fun ActionFeedbackStatus.messageStateLabel(): String = when (this) {
    ActionFeedbackStatus.IDLE -> "Idle"
    ActionFeedbackStatus.QUEUED -> "Queued"
    ActionFeedbackStatus.RUNNING -> "Running"
    ActionFeedbackStatus.INFO -> "Information"
    ActionFeedbackStatus.SUCCESS -> "Success"
    ActionFeedbackStatus.PARTIAL_SUCCESS -> "Partial success"
    ActionFeedbackStatus.WARNING -> "Warning"
    ActionFeedbackStatus.ERROR -> "Error"
    ActionFeedbackStatus.CANCELLED -> "Cancelled"
}
